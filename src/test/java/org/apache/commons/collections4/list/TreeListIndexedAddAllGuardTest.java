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
package org.apache.commons.collections4.list;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Checks which path {@link TreeList#addAll(int, Collection)} takes on both sides of its source-type
 * guard and of its size and capacity splits.
 *
 * <p>The linear splice ({@code SlotStore.insertRange}) is taken only when the receiver is an exact
 * {@code TreeList} holding at least 4096 elements, the source is an exact {@code ArrayList} or a
 * different exact {@code TreeList} (any other source class satisfies
 * {@code c.getClass() != ArrayList.class && c.getClass() != TreeList.class} and is refused), the index
 * is in range, at least {@code size - (size >>> 1)} elements are added, and the result fits in the
 * receiver's existing slot capacity. Every other input takes the inherited
 * {@code AbstractList.addAll} path, which iterates the source and inserts one element at a time.</p>
 *
 * <p>Receivers are built with spare slot capacity (a larger list whose tail is then cleared, as the
 * recycled case of {@code TreeListIndexedBulkContract} does), so both sides of the added-count split
 * and of the capacity check are reachable. The path taken is observed rather than inferred:</p>
 * <ul>
 * <li>the splice rebuilds the whole tree, so the root of every subtree sits at the middle of its
 * range; one-at-a-time insertion does not produce that shape for any input used here;</li>
 * <li>an {@code ArrayList} subclass that counts its calls shows that a refused source is iterated
 * once and never read by index, which the splice would do;</li>
 * <li>the other refused sources would fail the splice's {@code ArrayList} cast.</li>
 * </ul>
 * <p>Contents are always compared with {@link ArrayList#addAll(int, Collection)}.</p>
 */
class TreeListIndexedAddAllGuardTest {

    /** Extra elements the receiver is first built with, then cleared, to leave free slots behind. */
    private static final int SPARE = 4096;

    /** Source classes that the source-type guard sends to the inherited path. */
    private static final String[] REFUSED_SOURCES = {"LinkedList", "Arrays.asList", "ArrayList subclass",
        "TreeList subclass"};

    /** An {@code ArrayList} subclass that records how the inherited path reads it. */
    private static final class CountingArrayList extends ArrayList<Integer> {
        private static final long serialVersionUID = 1L;
        private int iterators;
        private int indexedReads;

        CountingArrayList(final Collection<Integer> values) {
            super(values);
        }

        @Override
        public Iterator<Integer> iterator() {
            iterators++;
            return super.iterator();
        }

        @Override
        public Integer get(final int index) {
            indexedReads++;
            return super.get(index);
        }
    }

    /** A {@code TreeList} subclass receiver that counts single-element inserts. */
    private static final class CountingTreeList extends TreeList<Integer> {
        private int inserts;

        CountingTreeList(final Collection<Integer> values) {
            super(values);
        }

        @Override
        public void add(final int index, final Integer value) {
            inserts++;
            super.add(index, value);
        }
    }

    private static ArrayList<Integer> range(final int from, final int count) {
        final ArrayList<Integer> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(from + i);
        }
        return values;
    }

    /** Fills {@code list} with {@code size + SPARE} elements and clears the tail, keeping the slots. */
    private static <T extends TreeList<Integer>> T withSpareCapacity(final T list, final int size) {
        list.subList(size, size + SPARE).clear();
        return list;
    }

    private static TreeList<Integer> receiver(final int size) {
        return withSpareCapacity(new TreeList<>(range(0, size + SPARE)), size);
    }

    private static Collection<Integer> refusedSource(final String kind, final ArrayList<Integer> values) {
        switch (kind) {
            case "LinkedList":
                return new LinkedList<>(values);
            case "Arrays.asList":
                return Arrays.asList(values.toArray(new Integer[0]));
            case "ArrayList subclass":
                return new CountingArrayList(values);
            default:
                final TreeList<Integer> subclass = new TreeList<Integer>() {
                };
                subclass.addAll(values);
                return subclass;
        }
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

    private static Object slots(final TreeList<?> list) {
        return field(list, TreeList.class, "slots");
    }

    /** The number of slots the receiver can use without growing its lanes. */
    private static int capacity(final TreeList<?> list) {
        final Object store = slots(list);
        return ((Object[]) field(store, store.getClass(), "values")).length;
    }

    /** True when every subtree's root is at offset {@code n >>> 1} of its range, as the splice rebuilds it. */
    private static boolean isMiddleRooted(final TreeList<?> list) {
        final Object store = slots(list);
        final int[] left = (int[]) field(store, store.getClass(), "left");
        final int[] right = (int[]) field(store, store.getClass(), "right");
        final byte[] state = (byte[]) field(store, store.getClass(), "state");
        final int root = (Integer) field(list, TreeList.class, "root");
        return middleRootedSize(root, left, right, state) == list.size();
    }

    /** Returns the subtree size, or -1 when some root in it is not at the middle of its range. */
    private static int middleRootedSize(final int slot, final int[] left, final int[] right, final byte[] state) {
        if (slot < 0) {
            return 0;
        }
        // State bit 1 marks a left thread and bit 2 a right thread instead of a child link.
        final int leftSize = (state[slot] & 1) != 0 ? 0 : middleRootedSize(left[slot], left, right, state);
        final int rightSize = (state[slot] & 2) != 0 ? 0 : middleRootedSize(right[slot], left, right, state);
        if (leftSize < 0 || rightSize < 0) {
            return -1;
        }
        final int total = leftSize + rightSize + 1;
        return leftSize == total >>> 1 ? total : -1;
    }

    @Test
    void exactSourcesTakeTheSpliceExactlyOnTheEligibleSideOfEachSplit() {
        for (final int size : new int[] {4095, 4096, 4097}) {
            final int half = size - (size >>> 1);
            final int capacity = capacity(receiver(size));
            final int fits = capacity - size;
            // Below and at the added-count split, one past it, then exactly filling and overflowing the slots.
            for (final int added : new int[] {half - 1, half, half + 1, fits, fits + 1}) {
                final boolean splice = size >= 4096 && added >= half && added <= fits;
                for (final int index : new int[] {0, size / 2, size}) {
                    for (final boolean treeSource : new boolean[] {false, true}) {
                        final String label = "size=" + size + " added=" + added + " index=" + index
                                + " source=" + (treeSource ? "TreeList" : "ArrayList");
                        final TreeList<Integer> actual = receiver(size);
                        assertEquals(capacity, capacity(actual), label + " setup capacity");
                        final ArrayList<Integer> values = range(1_000_000, added);
                        final Collection<Integer> source = treeSource ? new TreeList<>(values) : new ArrayList<>(values);
                        final ArrayList<Integer> expected = range(0, size);
                        expected.addAll(index, values);
                        assertTrue(actual.addAll(index, source), label);
                        assertEquals(expected, actual, label);
                        assertEquals(splice, isMiddleRooted(actual), label + " splice taken");
                        if (splice) {
                            assertEquals(capacity, capacity(actual), label + " splice never grows the lanes");
                        }
                        assertEquals(values, new ArrayList<>(source), label + " source unchanged");
                        actual.add(index, -1);
                        expected.add(index, -1);
                        assertEquals(expected, actual, label + " follow-up insert");
                    }
                }
            }
        }
    }

    @Test
    void refusedSourcesAreIteratedOnceByTheInheritedPathWhereTheSpliceIsOtherwiseEligible() {
        final int size = 4096;
        final int half = size - (size >>> 1);
        final int fits = capacity(receiver(size)) - size;
        for (final int added : new int[] {half, fits}) {
            for (final int index : new int[] {0, size / 2, size}) {
                for (final String kind : REFUSED_SOURCES) {
                    final String label = "added=" + added + " index=" + index + " source=" + kind;
                    final TreeList<Integer> actual = receiver(size);
                    final ArrayList<Integer> values = range(1_000_000, added);
                    final Collection<Integer> source = refusedSource(kind, values);
                    final ArrayList<Integer> expected = range(0, size);
                    expected.addAll(index, values);
                    assertTrue(actual.addAll(index, source), label);
                    if (source instanceof CountingArrayList) {
                        final CountingArrayList counting = (CountingArrayList) source;
                        assertEquals(1, counting.iterators, label + " iterator calls");
                        assertEquals(0, counting.indexedReads, label + " get(int) calls");
                    }
                    assertEquals(expected, actual, label);
                    assertFalse(isMiddleRooted(actual), label + " inherited path");
                    assertEquals(values, new ArrayList<>(source), label + " source unchanged");
                }
            }
        }
    }

    @Test
    void subclassReceiverInsertsOneElementAtATime() {
        for (final int size : new int[] {4095, 4096}) {
            final int added = size - (size >>> 1);
            final CountingTreeList actual = withSpareCapacity(new CountingTreeList(range(0, size + SPARE)), size);
            final ArrayList<Integer> values = range(-3000, added);
            final ArrayList<Integer> expected = range(0, size);
            expected.addAll(size / 3, values);
            assertTrue(actual.addAll(size / 3, values), "size=" + size);
            assertEquals(added, actual.inserts, "subclass receiver inserts size=" + size);
            assertEquals(expected, actual, "subclass receiver size=" + size);
        }
    }

    @Test
    void rejectedArgumentsThrowLikeAbstractListAndLeaveTheReceiverUnchanged() {
        for (final int size : new int[] {0, 4095, 4096}) {
            final TreeList<Integer> list = receiver(size);
            final ArrayList<Integer> source = range(-5, 3000);
            final List<Integer> unchanged = range(0, size);
            assertThrows(IndexOutOfBoundsException.class, () -> list.addAll(-1, source), "negative index");
            assertThrows(IndexOutOfBoundsException.class, () -> list.addAll(size + 1, source), "index past size");
            assertThrows(NullPointerException.class, () -> list.addAll(0, null), "null source");
            assertEquals(unchanged, list, "size=" + size);
        }
        // Adding the receiver to itself keeps the inherited fail-fast iteration.
        final TreeList<Integer> self = receiver(4096);
        assertThrows(ConcurrentModificationException.class, () -> self.addAll(0, self), "self insertion");
    }
}
