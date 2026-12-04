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

import java.util.Random;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Pins the batch-strategy guards of the sparse index store on boundary inputs.
 *
 * <p>When a {@link SparseBloomFilter} merges an exact sparse or dense peer it either inserts the
 * peer's indices one at a time or scans its own sorted lane once. The choice is made by
 * {@code small || size != 0 && (long) peer * (height + 1) < (long) size + peer} (the dense peer
 * adds a word-density term). Whichever strategy the guard selects, the receiver must publish the
 * same sorted union, so every combination below is checked against an independent oracle.</p>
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

    private static void assertUnion(final SparseBloomFilter receiver, final int[] expected, final String label) {
        assertArrayEquals(expected, receiver.asIndexArray(), label);
        assertEquals(expected.length, receiver.cardinality(), label);
        for (final int index : expected) {
            assertTrue(receiver.contains(IndexExtractor.fromIndexArray(index)), label);
        }
    }

    @Test
    void sparsePeerMergePublishesTheSortedUnionOnBothSidesOfTheGuard() {
        final Shape shape = Shape.fromKM(3, 1 << 14);
        final Random random = new Random(0x5EEDL);
        for (final int receiverSize : RECEIVER_SIZES) {
            for (final int peerSize : PEER_SIZES) {
                for (final int sharedPercent : new int[] {0, 50, 100}) {
                    final int[] base = distinct(random, receiverSize, shape.getNumberOfBits(), new int[0], 0);
                    final int[] peer = distinct(random, peerSize, shape.getNumberOfBits(), base, sharedPercent);
                    final String label = "receiver=" + receiverSize + " peer=" + peerSize + " shared=" + sharedPercent;
                    final SparseBloomFilter receiver = sparse(shape, base);
                    final SparseBloomFilter source = sparse(shape, peer);
                    assertTrue(receiver.merge((IndexExtractor) source), label);
                    assertUnion(receiver, union(base, peer), label);
                    assertArrayEquals(peer, source.asIndexArray(), label + " peer unchanged");
                }
            }
        }
    }

    @Test
    void densePeerMergePublishesTheSortedUnionOnBothSidesOfTheGuard() {
        final Random random = new Random(0xD3E5L);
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
                    final SimpleBloomFilter source = dense(shape, peer);
                    assertTrue(receiver.merge((IndexExtractor) source), label);
                    assertUnion(receiver, union(base, peer), label);
                    assertArrayEquals(peer, source.asIndexArray(), label + " peer unchanged");
                }
            }
        }
    }

    @Test
    void selfAndEmptyPeerMergesLeaveTheReceiverUnchanged() {
        final Shape shape = Shape.fromKM(3, 1 << 12);
        final int[] base = distinct(new Random(7), 40, shape.getNumberOfBits(), new int[0], 0);
        final SparseBloomFilter receiver = sparse(shape, base);
        assertTrue(receiver.merge((IndexExtractor) receiver));
        assertUnion(receiver, base, "self merge");
        assertTrue(receiver.merge((IndexExtractor) new SparseBloomFilter(shape)));
        assertUnion(receiver, base, "empty sparse peer");
        assertTrue(receiver.merge((IndexExtractor) new SimpleBloomFilter(shape)));
        assertUnion(receiver, base, "empty dense peer");
    }
}
