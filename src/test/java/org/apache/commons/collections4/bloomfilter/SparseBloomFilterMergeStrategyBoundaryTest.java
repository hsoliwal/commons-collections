/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
/*
 * Copyright 2026 Hitesh Soliwal and Contributors to the Synexia Project.
 * SPDX-License-Identifier: Apache-2.0
 */
package org.apache.commons.collections4.bloomfilter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Checks which batch strategy the sparse index store uses on both sides of its guards.
 *
 * <p>When a {@link SparseBloomFilter} merges an exact sparse or dense peer it either inserts the
 * peer's indices one at a time into its AVL tree, or scans its own sorted lane once, splices the
 * missing indices in and rebuilds the tree. It inserts when
 * {@code peer < 32 || size != 0 && (long) peer * (height + 1) < (long) size + peer}; a dense peer
 * also inserts when its bit map has more than two words per set bit.</p>
 *
 * <p>Every case is a differential test of the published indices against a sorted-set union. The
 * strategy taken is observed through the tree links as well:</p>
 * <ul>
 * <li>where the guard selects insertion, or nothing is missing, the receiver's links must equal those
 * of a reference that receives the same indices through the generic one-at-a-time
 * {@link IndexExtractor} merge;</li>
 * <li>otherwise the receiver must be rebuilt with the root of every subtree at the middle of its
 * range.</li>
 * </ul>
 * <p>The two shapes differ in many of these cases (counted and required on each side of each guard),
 * so a guard that always or never selects the scan fails here.</p>
 */
class SparseBloomFilterMergeStrategyBoundaryTest {

    /** Peer cardinalities around the {@code < 32} small-batch boundary. */
    private static final int[] PEER_SIZES = {0, 1, 31, 32, 33, 64, 257};

    /** Receiver cardinalities: empty ({@code size != 0} is false), tiny, and large (height term). */
    private static final int[] RECEIVER_SIZES = {0, 1, 2, 31, 32, 33, 100, 1000, 4000};

    private static int[] distinct(final Random random, final int count, final int bits, final int[] shared,
            final int sharedPercent) {
        final TreeSet<Integer> values = new TreeSet<>();
        if (shared.length > 0) {
            final int fromShared = Math.min(shared.length, count * sharedPercent / 100);
            for (int i = 0; i < fromShared; i++) {
                values.add(shared[i * shared.length / fromShared]);
            }
        }
        while (values.size() < count) {
            values.add(random.nextInt(bits));
        }
        return values.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int[] union(final int[] left, final int[] right) {
        final TreeSet<Integer> values = new TreeSet<>();
        for (final int value : left) {
            values.add(value);
        }
        for (final int value : right) {
            values.add(value);
        }
        return values.stream().mapToInt(Integer::intValue).toArray();
    }

    private static SparseBloomFilter sparse(final Shape shape, final int[] indices) {
        final SparseBloomFilter filter = new SparseBloomFilter(shape);
        filter.merge(IndexExtractor.fromIndexArray(indices));
        return filter;
    }

    private static SimpleBloomFilter dense(final Shape shape, final int[] indices) {
        final SimpleBloomFilter filter = new SimpleBloomFilter(shape);
        filter.merge(IndexExtractor.fromIndexArray(indices));
        return filter;
    }

    private static Object field(final Object owner, final Class<?> type, final String name) {
        try {
            final Field member = type.getDeclaredField(name);
            member.setAccessible(true);
            return member.get(owner);
        } catch (final ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object store(final SparseBloomFilter filter) {
        return field(filter, SparseBloomFilter.class, "indices");
    }

    private static Object lane(final SparseBloomFilter filter, final String name) {
        final Object store = store(filter);
        return field(store, store.getClass(), name);
    }

    /** The height of the receiver's tree, -1 when empty, as the guard reads it. */
    private static int height(final SparseBloomFilter filter) {
        final int root = (Integer) lane(filter, "root");
        return root < 0 ? -1 : ((byte[]) lane(filter, "heights"))[root];
    }

    /** The tree links: the root, then the left child, right child and height of each used slot. */
    private static List<Integer> links(final SparseBloomFilter filter) {
        final int size = (Integer) lane(filter, "size");
        final int[] left = (int[]) lane(filter, "left");
        final int[] right = (int[]) lane(filter, "right");
        final byte[] heights = (byte[]) lane(filter, "heights");
        final List<Integer> links = new ArrayList<>(3 * size + 1);
        links.add((Integer) lane(filter, "root"));
        for (int slot = 0; slot < size; slot++) {
            links.add(left[slot]);
            links.add(right[slot]);
            links.add((int) heights[slot]);
        }
        return links;
    }

    /** True when every subtree's root is at offset {@code n >>> 1} of its range, as the scan rebuilds it. */
    private static boolean isMiddleRooted(final SparseBloomFilter filter) {
        final int size = (Integer) lane(filter, "size");
        final int root = (Integer) lane(filter, "root");
        return middleRootedSize(root, (int[]) lane(filter, "left"), (int[]) lane(filter, "right")) == size;
    }

    /** Returns the subtree size, or -1 when some root in it is not at the middle of its range. */
    private static int middleRootedSize(final int slot, final int[] left, final int[] right) {
        if (slot < 0) {
            return 0;
        }
        final int leftSize = middleRootedSize(left[slot], left, right);
        final int rightSize = middleRootedSize(right[slot], left, right);
        if (leftSize < 0 || rightSize < 0) {
            return -1;
        }
        final int total = leftSize + rightSize + 1;
        return leftSize == total >>> 1 ? total : -1;
    }

    private static void assertUnion(final SparseBloomFilter receiver, final int[] expected, final String label) {
        assertArrayEquals(expected, receiver.asIndexArray(), label);
        assertEquals(expected.length, receiver.cardinality(), label);
        for (final int index : expected) {
            assertTrue(receiver.contains(IndexExtractor.fromIndexArray(index)), label);
        }
    }

    /**
     * Asserts the strategy taken and returns 1 when the two strategies leave different links here,
     * that is when this case would expose a guard that picked the other strategy.
     */
    private static int assertStrategy(final SparseBloomFilter receiver, final SparseBloomFilter reference,
            final boolean insert, final boolean missing, final String label) {
        if (insert || !missing) {
            assertEquals(links(reference), links(receiver), label + " one-at-a-time insertion");
        } else {
            assertTrue(isMiddleRooted(receiver), label + " sorted scan and rebuild");
        }
        return missing && !isMiddleRooted(reference) ? 1 : 0;
    }

    @Test
    void sparsePeerMergeTakesTheStrategyItsGuardSelects() {
        final Shape shape = Shape.fromKM(3, 1 << 14);
        final Random random = new Random(0x5EEDL);
        final int[] distinguishing = new int[2];
        for (final int receiverSize : RECEIVER_SIZES) {
            for (final int peerSize : PEER_SIZES) {
                for (final int sharedPercent : new int[] {0, 50, 100}) {
                    final int[] base = distinct(random, receiverSize, shape.getNumberOfBits(), new int[0], 0);
                    final int[] peer = distinct(random, peerSize, shape.getNumberOfBits(), base, sharedPercent);
                    final String label = "receiver=" + receiverSize + " peer=" + peerSize + " shared=" + sharedPercent;
                    final SparseBloomFilter receiver = sparse(shape, base);
                    final SparseBloomFilter reference = sparse(shape, base);
                    final SparseBloomFilter source = sparse(shape, peer);
                    final int height = height(receiver);
                    final boolean smallBatch = peerSize < 32;
                    final boolean cheaperToInsert = receiverSize != 0
                            && (long) peerSize * (height + 1) < (long) receiverSize + peerSize;
                    final boolean insert = smallBatch || cheaperToInsert;
                    final int[] expected = union(base, peer);
                    reference.merge(IndexExtractor.fromIndexArray(peer));
                    assertTrue(receiver.merge((IndexExtractor) source), label);
                    assertUnion(receiver, expected, label);
                    assertArrayEquals(peer, source.asIndexArray(), label + " peer unchanged");
                    distinguishing[insert ? 0 : 1] += assertStrategy(receiver, reference, insert,
                            expected.length > base.length, label);
                }
            }
        }
        assertTrue(distinguishing[0] > 0, "insertion cases that a scan would change");
        assertTrue(distinguishing[1] > 0, "scan cases that insertion would change");
    }

    @Test
    void densePeerMergeTakesTheStrategyItsGuardSelects() {
        final Random random = new Random(0xD3E5L);
        final int[] distinguishing = new int[2];
        for (final int bits : new int[] {64, 1 << 10, 1 << 14}) {
            final Shape shape = Shape.fromKM(3, bits);
            final int words = BitMaps.numberOfBitMaps(bits);
            // count < 32, and the density term (long) words > (long) count * 2L, each on both sides.
            final int[] peerSizes = {0, 1, 31, 32, 33, words / 2 - 1, words / 2, words / 2 + 1, bits / 2, bits};
            for (final int receiverSize : RECEIVER_SIZES) {
                if (receiverSize > bits) {
                    continue;
                }
                for (final int peerSize : peerSizes) {
                    if (peerSize < 0 || peerSize > bits) {
                        continue;
                    }
                    final int[] base = distinct(random, receiverSize, bits, new int[0], 0);
                    final int[] peer = distinct(random, peerSize, bits, base, 50);
                    final String label = "bits=" + bits + " receiver=" + receiverSize + " peer=" + peerSize;
                    final SparseBloomFilter receiver = sparse(shape, base);
                    final SparseBloomFilter reference = sparse(shape, base);
                    final SimpleBloomFilter source = dense(shape, peer);
                    final int height = height(receiver);
                    final boolean smallBatch = peerSize < 32;
                    final boolean sparseWords = (long) words > (long) peerSize * 2L;
                    final boolean cheaperToInsert = receiverSize != 0
                            && (long) peerSize * (height + 1) < (long) receiverSize + peerSize;
                    final boolean insert = smallBatch || sparseWords || cheaperToInsert;
                    final int[] expected = union(base, peer);
                    reference.merge(IndexExtractor.fromIndexArray(peer));
                    assertTrue(receiver.merge((IndexExtractor) source), label);
                    assertUnion(receiver, expected, label);
                    assertArrayEquals(peer, source.asIndexArray(), label + " peer unchanged");
                    distinguishing[insert ? 0 : 1] += assertStrategy(receiver, reference, insert,
                            expected.length > base.length, label);
                }
            }
        }
        assertTrue(distinguishing[0] > 0, "insertion cases that a scan would change");
        assertTrue(distinguishing[1] > 0, "scan cases that insertion would change");
    }

    @Test
    void selfAndEmptyPeerMergesLeaveTheReceiverUnchanged() {
        final Shape shape = Shape.fromKM(3, 1 << 12);
        final int[] base = distinct(new Random(7), 40, shape.getNumberOfBits(), new int[0], 0);
        final SparseBloomFilter receiver = sparse(shape, base);
        final List<Integer> links = links(receiver);
        assertTrue(receiver.merge((IndexExtractor) receiver));
        assertUnion(receiver, base, "self merge");
        assertTrue(receiver.merge((IndexExtractor) new SparseBloomFilter(shape)));
        assertUnion(receiver, base, "empty sparse peer");
        assertTrue(receiver.merge((IndexExtractor) new SimpleBloomFilter(shape)));
        assertUnion(receiver, base, "empty dense peer");
        assertEquals(links, links(receiver), "tree links unchanged");
    }
}
