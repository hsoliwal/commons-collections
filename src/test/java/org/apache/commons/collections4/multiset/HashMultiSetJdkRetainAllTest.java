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
package org.apache.commons.collections4.multiset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;

import org.apache.commons.collections4.MultiSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Tests counted retention against exact JDK membership collections. */
class HashMultiSetJdkRetainAllTest {

    private static final class CallbackKey {
        private final IllegalStateException failure = new IllegalStateException("key callback");
        private int calls;
        private int failAt;
        private boolean hashCallback;

        @Override
        public boolean equals(final Object other) {
            if (!hashCallback && ++calls == failAt) {
                throw failure;
            }
            return this == other;
        }

        @Override
        public int hashCode() {
            if (hashCallback && ++calls == failAt) {
                throw failure;
            }
            return 1;
        }
    }

    private static final class StoredCallbackKey {
        private boolean armed;

        @Override
        public boolean equals(final Object other) {
            if (armed) {
                throw new IllegalStateException("stored key equality");
            }
            return this == other;
        }

        @Override
        public int hashCode() {
            if (armed) {
                throw new IllegalStateException("stored key hash");
            }
            return 1;
        }
    }

    private static final class ThrowingSizeMap extends HashMap<Object, AbstractMapMultiSet.MutableInteger> {
        private static final long serialVersionUID = 1L;

        @Override
        public int size() {
            throw new IllegalStateException("size callback");
        }
    }

    private static List<Collection<Object>> memberships() {
        return Arrays.<Collection<Object>>asList(new HashSet<>(64), new ArrayList<>());
    }

    @Test
    void keepsAllOccurrencesForScalarAndNullMembership() {
        final Object[] kept = {null, "string", Integer.valueOf(7), Long.valueOf(8), Boolean.TRUE};
        final Object[] removed = {Byte.valueOf((byte) 9), Short.valueOf((short) 10), Character.valueOf('x'),
            Float.valueOf(Float.NaN), Double.valueOf(-0.0)};
        for (final Collection<Object> retained : memberships()) {
            final HashMultiSet<Object> multiset = new HashMultiSet<>();
            for (final Object value : kept) {
                multiset.add(value, 64);
                retained.add(value);
            }
            for (final Object value : removed) {
                multiset.add(value, 64);
            }

            assertTrue(multiset.retainAll(retained));
            assertFalse(multiset.retainAll(retained));

            assertEquals(320, multiset.size());
            for (final Object value : kept) {
                assertEquals(64, multiset.getCount(value));
            }
            for (final Object value : removed) {
                assertEquals(0, multiset.getCount(value));
            }
        }
    }

    @Test
    void preservesDetachedEntryAndOccurrenceIteratorState() {
        for (final Collection<Object> retained : memberships()) {
            final HashMultiSet<Object> multiset = new HashMultiSet<>();
            multiset.add("remove", 256);
            final MultiSet.Entry<Object> entry = multiset.entrySet().iterator().next();
            final Iterator<Object> occurrences = multiset.iterator();
            assertEquals("remove", occurrences.next());

            assertTrue(multiset.retainAll(retained));

            assertTrue(multiset.isEmpty());
            assertEquals(1, entry.getCount());
            assertEquals("remove", occurrences.next());
        }
    }

    @Test
    void preservesCustomDestinationMapCallbacks() {
        for (final Collection<Object> retained : memberships()) {
            final HashMultiSet<Object> multiset = new HashMultiSet<>();
            multiset.setMap(new ThrowingSizeMap());
            multiset.add("remove", 256);

            assertTrue(multiset.retainAll(retained));

            assertEquals(0, multiset.size());
            assertEquals(0, multiset.getCount("remove"));
        }
    }

    @Test
    void preservesCustomKeyFailureAndCompletedRemovals() {
        for (final Collection<Object> retained : memberships()) {
            final CallbackKey key = new CallbackKey();
            final HashMultiSet<Object> multiset = new HashMultiSet<>();
            multiset.add(key, 256);
            retained.add("different");
            key.hashCallback = retained instanceof HashSet;
            key.calls = 0;
            key.failAt = 5;

            assertSame(key.failure, assertThrows(IllegalStateException.class, () -> multiset.retainAll(retained)));

            assertEquals(5, key.calls);
            assertEquals(252, multiset.size());
            assertEquals(252, multiset.getCount(key));
        }
    }

    @Test
    void preservesMembershipSubclassFailureAndCompletedRemovals() {
        final int[] calls = {0};
        final IllegalStateException failure = new IllegalStateException("membership callback");
        final Collection<Object> list = new ArrayList<Object>() {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean contains(final Object value) {
                if (++calls[0] == 5) {
                    throw failure;
                }
                return false;
            }
        };
        final Collection<Object> set = new HashSet<Object>() {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean contains(final Object value) {
                if (++calls[0] == 5) {
                    throw failure;
                }
                return false;
            }
        };
        for (final Collection<Object> retained : Arrays.asList(list, set)) {
            calls[0] = 0;
            final HashMultiSet<Object> multiset = new HashMultiSet<>();
            multiset.add("remove", 256);

            assertSame(failure, assertThrows(IllegalStateException.class, () -> multiset.retainAll(retained)));

            assertEquals(5, calls[0]);
            assertEquals(252, multiset.size());
            assertEquals(252, multiset.getCount("remove"));
        }
    }

    @Test
    void doesNotInvokeStoredMembershipKeyCallbacks() {
        for (final Collection<Object> retained : memberships()) {
            final List<StoredCallbackKey> keys = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                final StoredCallbackKey key = new StoredCallbackKey();
                keys.add(key);
                retained.add(key);
            }
            retained.add(Integer.valueOf(2));
            retained.add(null);
            for (final StoredCallbackKey key : keys) {
                key.armed = true;
            }
            final HashMultiSet<Object> multiset = new HashMultiSet<>();
            multiset.add(Integer.valueOf(1), 256);
            multiset.add(Integer.valueOf(2), 128);
            multiset.add(null, 128);

            assertTrue(multiset.retainAll(retained));

            assertEquals(256, multiset.size());
            assertEquals(0, multiset.getCount(Integer.valueOf(1)));
            assertEquals(128, multiset.getCount(Integer.valueOf(2)));
            assertEquals(128, multiset.getCount(null));
        }
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void retainsExactSizeAfterRemovingSaturatedCounts() {
        for (final Collection<Object> retained : memberships()) {
            final HashMultiSet<Object> multiset = new HashMultiSet<>();
            multiset.add("keep", Integer.MAX_VALUE);
            multiset.add("remove", Integer.MAX_VALUE);
            retained.add("keep");

            assertTrue(multiset.retainAll(retained));

            assertEquals(Integer.MAX_VALUE, multiset.size());
            assertEquals(Integer.MAX_VALUE, multiset.getCount("keep"));
            assertEquals(0, multiset.getCount("remove"));
            multiset.remove("keep", Integer.MAX_VALUE - 7);
            assertEquals(7, multiset.size());
        }
    }
}
