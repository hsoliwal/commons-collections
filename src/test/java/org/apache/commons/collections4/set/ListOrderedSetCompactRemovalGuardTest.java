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
package org.apache.commons.collections4.set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Checks the receiver/argument guard of {@link ListOrderedSet#removeAll(Collection)} on boundary inputs.
 *
 * <p>The single-pass compaction is refused when
 * {@code coll != this && (coll.getClass() != HashSet.class || size() < 8192 || coll.size() < 1024)}
 * (among other receiver checks); a removal of the set from itself always qualifies. A refused
 * argument is iterated once and each element is removed through {@code remove(Object)}.</p>
 *
 * <p>Every case is a differential test against an independent {@link LinkedHashSet} oracle: same
 * elements removed, survivors in their order, the decorated set and the order list consistent, same
 * result. Two cases also observe the path taken:</p>
 * <ul>
 * <li>a {@code HashSet} subclass argument that counts its calls must be iterated once and never
 * queried with {@code contains}, which the compaction does for every element of the receiver, even
 * at sizes where only its class refuses it;</li>
 * <li>removing the set from itself must clear it; the inherited path would iterate the set while
 * removing from it and fail with a {@code ConcurrentModificationException}.</li>
 * </ul>
 * <p>For an exact {@code HashSet} below the size thresholds both paths run no user code and leave the
 * same state, so that side of the guard is covered by the differential comparison only.</p>
 */
class ListOrderedSetCompactRemovalGuardTest {

    /** A {@code HashSet} subclass argument that records how {@code removeAll} reads it. */
    private static final class CountingHashSet extends HashSet<Integer> {
        private static final long serialVersionUID = 1L;
        private int iterators;
        private int queries;

        CountingHashSet(final Collection<Integer> values) {
            super(values);
        }

        @Override
        public boolean contains(final Object value) {
            queries++;
            return super.contains(value);
        }

        @Override
        public Iterator<Integer> iterator() {
            iterators++;
            return super.iterator();
        }
    }

    private static ListOrderedSet<Integer> orderedSet(final int size) {
        final ListOrderedSet<Integer> set = new ListOrderedSet<>();
        // Insertion order differs from natural order so order preservation is observable.
        for (int i = 0; i < size; i++) {
            set.add(Integer.valueOf((int) ((i * 2_654_435_761L) % 1_000_003)));
        }
        return set;
    }

    private static List<Integer> selection(final List<Integer> order, final int count) {
        final List<Integer> picked = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            // Every other element, then elements that are absent from the receiver.
            picked.add(i < order.size() / 2 ? order.get(i * 2) : Integer.valueOf(-1 - i));
        }
        return picked;
    }

    private static Collection<Integer> argument(final String kind, final List<Integer> values) {
        switch (kind) {
            case "HashSet":
                return new HashSet<>(values);
            case "LinkedHashSet":
                return new LinkedHashSet<>(values);
            case "TreeSet":
                return new TreeSet<>(values);
            default:
                return new ArrayList<>(values);
        }
    }

    private static void assertConsistent(final ListOrderedSet<Integer> set, final List<Integer> expected,
            final String label) {
        assertEquals(expected, set.asList(), label);
        assertEquals(expected.size(), set.size(), label);
        assertEquals(new HashSet<>(expected), new HashSet<>(set.decorated()), label + " decorated set");
        // The set stays usable: re-adding a survivor is a no-op, a new element is appended.
        if (!expected.isEmpty()) {
            assertFalse(set.add(expected.get(0)), label + " survivor re-add");
        }
        assertTrue(set.add(Integer.valueOf(-2_000_000)), label + " append");
        assertEquals(Integer.valueOf(-2_000_000), set.get(set.size() - 1), label + " append position");
    }

    @Test
    void removeAllMatchesTheOracleOnBothSidesOfTheSizeAndTypeGuard() {
        for (final int size : new int[] {8191, 8192, 8193}) {
            for (final int count : new int[] {1023, 1024, 1025}) {
                for (final String kind : new String[] {"HashSet", "LinkedHashSet", "TreeSet", "ArrayList"}) {
                    final String label = "size=" + size + " count=" + count + " argument=" + kind;
                    final ListOrderedSet<Integer> set = orderedSet(size);
                    final LinkedHashSet<Integer> oracle = new LinkedHashSet<>(set.asList());
                    final Collection<Integer> coll = argument(kind, selection(set.asList(), count));
                    assertEquals(oracle.removeAll(coll), set.removeAll(coll), label);
                    assertConsistent(set, new ArrayList<>(oracle), label);
                }
            }
        }
    }

    @Test
    void hashSetSubclassArgumentIsIteratedOnceAndNeverQueried() {
        for (final int size : new int[] {8191, 8192, 8193}) {
            for (final int count : new int[] {1023, 1024, 1025}) {
                final String label = "size=" + size + " count=" + count;
                final ListOrderedSet<Integer> set = orderedSet(size);
                final LinkedHashSet<Integer> oracle = new LinkedHashSet<>(set.asList());
                final List<Integer> picked = selection(set.asList(), count);
                final CountingHashSet coll = new CountingHashSet(picked);
                assertTrue(oracle.removeAll(picked), label);
                assertTrue(set.removeAll(coll), label);
                assertEquals(1, coll.iterators, label + " iterator calls");
                assertEquals(0, coll.queries, label + " contains calls");
                assertConsistent(set, new ArrayList<>(oracle), label);
            }
        }
    }

    @Test
    void removeAllWithNoMatchReportsNoChangeAtTheBoundary() {
        for (final int size : new int[] {8191, 8192}) {
            final ListOrderedSet<Integer> set = orderedSet(size);
            final List<Integer> before = new ArrayList<>(set.asList());
            final HashSet<Integer> absent = new HashSet<>();
            for (int i = 0; i < 1024; i++) {
                absent.add(Integer.valueOf(-1 - i));
            }
            assertFalse(set.removeAll(absent), "size=" + size);
            assertConsistent(set, before, "no match size=" + size);
        }
    }

    @Test
    void removeAllOfItselfEmptiesTheSetOnBothSidesOfTheSizeGuard() {
        for (final int size : new int[] {1, 8191, 8192}) {
            final ListOrderedSet<Integer> set = orderedSet(size);
            assertTrue(set.removeAll(set), "size=" + size);
            assertConsistent(set, new ArrayList<>(), "self removal size=" + size);
        }
        final ListOrderedSet<Integer> empty = new ListOrderedSet<>();
        assertFalse(empty.removeAll(empty), "empty self removal");
    }
}
