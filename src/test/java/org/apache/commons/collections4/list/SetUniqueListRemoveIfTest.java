/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.commons.collections4.list;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SetUniqueListRemoveIfTest {
    private static <T> void assertConsistent(final SetUniqueList<T> actual, final List<T> expected) {
        assertEquals(expected, new ArrayList<>(actual));
        assertEquals(new HashSet<>(expected), actual.asSet());
        assertTrue(actual.containsAll(expected));
        assertEquals(expected.size(), actual.asSet().size());
    }

    @Test
    void statefulPredicateIsEvaluatedOncePerValueInListOrder() {
        final SetUniqueList<String> list = SetUniqueList.setUniqueList(new ArrayList<>(Arrays.asList("z", "a", "m")));
        final AtomicInteger calls = new AtomicInteger();
        final List<String> visited = new ArrayList<>();
        assertTrue(list.removeIf(value -> {
            visited.add(value);
            return calls.getAndIncrement() == 0;
        }));
        assertEquals(Arrays.asList("z", "a", "m"), visited);
        assertConsistent(list, Arrays.asList("a", "m"));
        assertFalse(list.contains("z"));
        assertTrue(list.add("z"));
        assertConsistent(list, Arrays.asList("a", "m", "z"));
    }

    @Test
    void arrayListFailurePreservesItsOriginalUnchangedContract() {
        final SetUniqueList<Integer> list = SetUniqueList.setUniqueList(new ArrayList<>(Arrays.asList(0, 1, 2)));
        final IllegalArgumentException expected = new IllegalArgumentException("predicate failure");
        assertSame(expected, assertThrows(IllegalArgumentException.class, () -> list.removeIf(n -> {
            if (n == 1) {
                throw expected;
            }
            return n == 0;
        })));
        assertConsistent(list, Arrays.asList(0, 1, 2));
    }

    @Test
    void linkedListFailureRetainsPartialMutationWithoutStaleSetEntries() {
        final SetUniqueList<Integer> list = SetUniqueList.setUniqueList(new LinkedList<>(Arrays.asList(0, 1, 2)));
        final AssertionError expected = new AssertionError("predicate failure");
        assertSame(expected, assertThrows(AssertionError.class, () -> list.removeIf(n -> {
            if (n == 1) {
                throw expected;
            }
            return n == 0;
        })));
        assertConsistent(list, Arrays.asList(1, 2));
        assertFalse(list.contains(0));
        assertTrue(list.add(0));
        assertConsistent(list, Arrays.asList(1, 2, 0));
    }

    @Test
    void nullAndEmptyContracts() {
        final SetUniqueList<Integer> list = SetUniqueList.setUniqueList(new ArrayList<>());
        assertThrows(NullPointerException.class, () -> list.removeIf(null));
        assertFalse(list.removeIf(n -> true));
        list.add(null);
        list.add(1);
        assertTrue(list.removeIf(n -> n == null));
        assertConsistent(list, Arrays.asList(1));
        assertFalse(list.removeIf(n -> false));
        assertTrue(list.removeIf(n -> true));
        assertConsistent(list, Arrays.asList());
    }

    @Test
    void everySmallMaskHasExactVisitCountAndStableOrder() {
        for (int n = 0; n <= 9; n++) {
            for (int mask = 0; mask < 1 << n; mask++) {
                final List<Integer> source = new ArrayList<>();
                final List<Integer> survivors = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    source.add(i);
                    if ((mask & (1 << i)) == 0) {
                        survivors.add(i);
                    }
                }
                final int selection = mask;
                final SetUniqueList<Integer> actual = SetUniqueList.setUniqueList(new ArrayList<>(source));
                final List<Integer> visited = new ArrayList<>();
                assertEquals(mask != 0, actual.removeIf(value -> {
                    visited.add(value);
                    return (selection & (1 << value)) != 0;
                }));
                assertEquals(source, visited);
                assertConsistent(actual, survivors);
            }
        }
    }
}
