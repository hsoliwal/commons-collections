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
// Copyright 2026 Hitesh Soliwal and Contributors to the Synexia Project.
package org.apache.commons.collections4.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** Empty value searches must preserve initialized storage and extension hooks. */
class HashedMapValueSearchTest {

    private static final class HookedMap extends HashedMap<Integer, Object> {
        private static final long serialVersionUID = 1L;
        private int reads;

        @Override
        protected HashEntry<Integer, Object> createEntry(final HashEntry<Integer, Object> next,
                final int hashCode, final Integer key, final Object value) {
            return new HashEntry<Integer, Object>(next, hashCode, key, value) {
                @Override
                public Object getValue() {
                    reads++;
                    return super.getValue();
                }
            };
        }
    }

    private static final class UninitializedMap extends AbstractHashedMap<Object, Object> {
        private UninitializedMap() {
            super();
        }
    }

    @Test
    void emptySearchRetainsStorageAndModificationState() {
        final HashedMap<Integer, Object> map = new HashedMap<>(1 << 18);
        final Object storage = map.data;
        final int changes = map.modCount;
        final Iterator<Integer> iterator = map.keySet().iterator();
        final Object probe = new Object() {
            @Override
            public boolean equals(final Object other) {
                throw new AssertionError("An empty search must not compare values");
            }

            @Override
            public int hashCode() {
                throw new AssertionError("Value searches must not hash the query");
            }
        };
        assertFalse(map.containsValue(null));
        assertFalse(map.containsValue(probe));
        assertFalse(map.values().contains(probe));
        assertSame(storage, map.data);
        assertEquals(changes, map.modCount);
        assertFalse(iterator.hasNext());
    }

    @Test
    void searchWorksAfterClearRemovalAndReuse() {
        final HashedMap<Integer, String> map = new HashedMap<>(1 << 12);
        map.put(1, "old");
        map.clear();
        assertFalse(map.containsValue("old"));
        assertFalse(map.containsValue(null));
        map.put(2, null);
        assertTrue(map.containsValue(null));
        map.remove(2);
        assertFalse(map.containsValue(null));
        map.put(3, "new");
        assertTrue(map.containsValue("new"));
        assertFalse(map.containsValue("old"));
    }

    @Test
    void subclassStorageStillUsesEntryHooksWhenSizeIsZero() {
        final HookedMap map = new HookedMap();
        map.put(1, "retained");
        // Package-level extensions can publish bucket storage independently of size.
        map.size = 0;
        assertTrue(map.containsValue("retained"));
        assertEquals(1, map.reads);
        assertFalse(map.containsValue(null));
        assertEquals(2, map.reads);
    }

    @Test
    void uninitializedStorageRetainsNullFailure() {
        final UninitializedMap map = new UninitializedMap();
        assertThrows(NullPointerException.class, () -> map.containsValue(null));
        assertThrows(NullPointerException.class, () -> map.containsValue("missing"));
        final HashedMap<Object, Object> exact = new HashedMap<>();
        exact.data = null;
        assertThrows(NullPointerException.class, () -> exact.containsValue(null));
        assertThrows(NullPointerException.class, () -> exact.containsValue("missing"));
    }

    @Test
    void populatedSearchRetainsQueryEqualityFailure() {
        final HashedMap<Integer, Object> map = new HashedMap<>();
        map.put(1, new Object());
        final RuntimeException failure = new IllegalArgumentException("query equality");
        final Object probe = new Object() {
            @Override
            public boolean equals(final Object other) {
                throw failure;
            }

            @Override
            public int hashCode() {
                throw new AssertionError("Value searches must not hash the query");
            }
        };
        assertSame(failure, assertThrows(IllegalArgumentException.class, () -> map.containsValue(probe)));
        assertEquals(1, map.size());
    }

    @Test
    void randomizedValueSearchMatchesJdkMap() {
        final HashedMap<Integer, Integer> actual = new HashedMap<>(1 << 12);
        final Map<Integer, Integer> expected = new HashMap<>();
        final Random random = new Random(20261129L);
        for (int step = 0; step < 5000; step++) {
            final Integer key = random.nextInt(32);
            final Integer value = random.nextInt(8) == 0 ? null : random.nextInt(64);
            switch (random.nextInt(8)) {
            case 0:
                expected.clear();
                actual.clear();
                break;
            case 1:
            case 2:
                assertEquals(expected.remove(key), actual.remove(key));
                break;
            default:
                assertEquals(expected.put(key, value), actual.put(key, value));
                break;
            }
            assertEquals(expected.containsValue(value), actual.containsValue(value));
            assertEquals(expected.containsValue(null), actual.containsValue(null));
            assertEquals(expected.size(), actual.size());
        }
    }
}
