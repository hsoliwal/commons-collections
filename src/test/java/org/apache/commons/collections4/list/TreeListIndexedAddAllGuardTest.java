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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Pins the source-type guard of {@link TreeList#addAll(int, Collection)} on boundary inputs.
 *
 * <p>The linear insert path is only taken when the receiver is an exact {@code TreeList}, the
 * source is not {@code null}, not the receiver, and is an exact {@code ArrayList} or exact
 * {@code TreeList} ({@code c.getClass() != ArrayList.class && c.getClass() != TreeList.class}
 * selects the inherited path), the index is in range and the receiver holds at least 4096
 * elements. Every combination must behave exactly like {@link ArrayList#addAll(int, Collection)}.</p>
 */
class TreeListIndexedAddAllGuardTest {

    private static final int[] RECEIVER_SIZES = {0, 1, 4095, 4096, 4097};

    /** Around the {@code added < size - (size >>> 1)} split for a 4096..4097 receiver. */
    private static final int[] ADDED_SIZES = {0, 1, 2047, 2048, 2049, 4096};

    private static final String[] SOURCE_KINDS = {"ArrayList", "TreeList", "LinkedList", "Arrays.asList",
        "ArrayList subclass", "TreeList subclass"};

    private static ArrayList<Integer> range(final int from, final int count) {
        final ArrayList<Integer> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(from + i);
        }
        return values;
    }

    private static Collection<Integer> source(final String kind, final ArrayList<Integer> values) {
        switch (kind) {
            case "ArrayList":
                return new ArrayList<>(values);
            case "TreeList":
                return new TreeList<>(values);
            case "LinkedList":
                return new LinkedList<>(values);
            case "Arrays.asList":
                return Arrays.asList(values.toArray(new Integer[0]));
            case "ArrayList subclass":
                return new ArrayList<Integer>(values) {
                    private static final long serialVersionUID = 1L;
                };
            default:
                final TreeList<Integer> subclass = new TreeList<Integer>() {
                };
                subclass.addAll(values);
                return subclass;
        }
    }

    @Test
    void indexedAddAllMatchesArrayListForEverySourceTypeAndBoundary() {
        for (final int size : RECEIVER_SIZES) {
            for (final int added : ADDED_SIZES) {
                for (final int index : new int[] {0, size / 2, size}) {
                    for (final String kind : SOURCE_KINDS) {
                        final String label = "size=" + size + " added=" + added + " index=" + index + " source=" + kind;
                        final TreeList<Integer> actual = new TreeList<>(range(0, size));
                        final ArrayList<Integer> expected = range(0, size);
                        final Collection<Integer> source = source(kind, range(1_000_000, added));
                        assertEquals(expected.addAll(index, source), actual.addAll(index, source), label);
                        assertEquals(expected.size(), actual.size(), label);
                        assertEquals(expected, actual, label);
                        assertEquals(range(1_000_000, added), new ArrayList<>(source), label + " source unchanged");
                        // The receiver keeps working as a list after either path.
                        actual.add(index, -1);
                        expected.add(index, -1);
                        assertEquals(expected, actual, label + " follow-up insert");
                    }
                }
            }
        }
    }

    @Test
    void subclassReceiverMatchesArrayListAtTheSizeBoundary() {
        for (final int size : new int[] {4095, 4096}) {
            final TreeList<Integer> actual = new TreeList<Integer>() {
            };
            actual.addAll(range(0, size));
            final ArrayList<Integer> expected = range(0, size);
            final ArrayList<Integer> source = range(-3000, 3000);
            assertEquals(expected.addAll(size / 3, source), actual.addAll(size / 3, source));
            assertEquals(expected, actual, "subclass receiver size=" + size);
        }
    }

    @Test
    void rejectedArgumentsThrowLikeAbstractListAndLeaveTheReceiverUnchanged() {
        for (final int size : new int[] {0, 4095, 4096}) {
            final TreeList<Integer> list = new TreeList<>(range(0, size));
            final ArrayList<Integer> source = range(-5, 3000);
            final List<Integer> unchanged = range(0, size);
            assertThrows(IndexOutOfBoundsException.class, () -> list.addAll(-1, source), "negative index");
            assertThrows(IndexOutOfBoundsException.class, () -> list.addAll(size + 1, source), "index past size");
            assertThrows(NullPointerException.class, () -> list.addAll(0, null), "null source");
            assertEquals(unchanged, list, "size=" + size);
        }
    }
}
