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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Pins the receiver/argument guard of {@link ListOrderedSet#removeAll(Collection)} on boundary inputs.
 *
 * <p>The single-pass compaction is refused when
 * {@code coll != this && (coll.getClass() != HashSet.class || size() < 8192 || coll.size() < 1024)}
 * (among other receiver checks); a removal of the set from itself always qualifies. Both the
 * compacting path and the inherited one-by-one path must remove the same elements, keep the
 * survivors' order, keep the decorated set and the order list consistent, and report the same
 * result as an independent {@link LinkedHashSet} oracle.</p>
 */
class ListOrderedSetCompactRemovalGuardTest {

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
