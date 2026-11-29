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

import java.util.AbstractSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import org.apache.commons.collections4.MultiSet;
import org.junit.jupiter.api.Test;

/** Tests count-aware retention and its inherited iterator contracts. */
class HashMultiSetRetainAllTest {

    private static final class CountingMembershipMap<E> extends HashMap<E, AbstractMapMultiSet.MutableInteger> {
        private static final long serialVersionUID = 1L;
        private int containsCalls;
        private int failAt;
        private final IllegalStateException failure = new IllegalStateException("backing map callback");

        @Override
        public boolean containsKey(final Object key) {
            containsCalls++;
            if (containsCalls == failAt) {
                throw failure;
            }
            return super.containsKey(key);
        }
    }

    private static final class ThrowingSizeMap<E> extends HashMap<E, AbstractMapMultiSet.MutableInteger> {
        private static final long serialVersionUID = 1L;

        @Override
        public int size() {
            throw new IllegalStateException("size callback");
        }
    }

    private static final class HashCallbackKey {
        private final IllegalStateException failure = new IllegalStateException("hash callback");
        private int calls;
        private int failAt;

        @Override
        public boolean equals(final Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            if (++calls == failAt) {
                throw failure;
            }
            return 1;
        }
    }

    private static final class IteratorMultiSet extends HashMultiSet<String> {
        private static final long serialVersionUID = 1L;
        private int nextCalls;
        private int removeCalls;

        @Override
        public Iterator<String> iterator() {
            final Iterator<String> delegate = super.iterator();
            return new Iterator<String>() {
                @Override
                public boolean hasNext() {
                    return delegate.hasNext();
                }

                @Override
                public String next() {
                    nextCalls++;
                    return delegate.next();
                }

                @Override
                public void remove() {
                    removeCalls++;
                    delegate.remove();
                }
            };
        }
    }

    private static final class ThrowingMembershipMultiSet extends HashMultiSet<String> {
        private static final long serialVersionUID = 1L;
        private final IllegalStateException failure = new IllegalStateException("membership callback");
        private int calls;

        @Override
        public boolean contains(final Object key) {
            if (++calls == 5) {
                throw failure;
            }
            return false;
        }
    }

    private static final class ThrowingRemovalMap<E> extends HashMap<E, AbstractMapMultiSet.MutableInteger> {
        private static final long serialVersionUID = 1L;
        private final IllegalStateException failure = new IllegalStateException("entry removal");

        @Override
        public Set<Map.Entry<E, AbstractMapMultiSet.MutableInteger>> entrySet() {
            final Set<Map.Entry<E, AbstractMapMultiSet.MutableInteger>> entries = super.entrySet();
            return new AbstractSet<Map.Entry<E, AbstractMapMultiSet.MutableInteger>>() {
                @Override
                public Iterator<Map.Entry<E, AbstractMapMultiSet.MutableInteger>> iterator() {
                    final Iterator<Map.Entry<E, AbstractMapMultiSet.MutableInteger>> delegate = entries.iterator();
                    return new Iterator<Map.Entry<E, AbstractMapMultiSet.MutableInteger>>() {
                        @Override
                        public boolean hasNext() {
                            return delegate.hasNext();
                        }

                        @Override
                        public Map.Entry<E, AbstractMapMultiSet.MutableInteger> next() {
                            return delegate.next();
                        }

                        @Override
                        public void remove() {
                            throw failure;
                        }
                    };
                }

                @Override
                public int size() {
                    return entries.size();
                }
            };
        }
    }

    @Test
    void preservesMembershipBackingMapCalls() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        multiset.add("keep", 128);
        multiset.add("remove", 256);
        multiset.add(null, 128);
        final HashMultiSet<String> retained = new HashMultiSet<>();
        // Protected map substitution must retain its per-occurrence callbacks.
        final CountingMembershipMap<String> membership = new CountingMembershipMap<>();
        retained.setMap(membership);
        retained.add("keep", 2);
        retained.add(null);

        assertTrue(multiset.retainAll(retained));

        assertEquals(512, membership.containsCalls);
        assertEquals(128, multiset.getCount("keep"));
        assertEquals(128, multiset.getCount(null));
        assertEquals(0, multiset.getCount("remove"));
        assertEquals(256, multiset.size());
        assertEquals(3, retained.size());
    }

    @Test
    void preservesMembershipBackingMapFailureAndCompletedRemovals() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        multiset.add("remove", 256);
        final HashMultiSet<String> retained = new HashMultiSet<>();
        final CountingMembershipMap<String> membership = new CountingMembershipMap<>();
        retained.setMap(membership);
        membership.failAt = 5;

        assertSame(membership.failure,
                assertThrows(IllegalStateException.class, () -> multiset.retainAll(retained)));

        assertEquals(5, membership.containsCalls);
        assertEquals(252, multiset.getCount("remove"));
        assertEquals(252, multiset.size());
    }

    @Test
    void preservesDestinationBackingMapCallbacks() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        multiset.setMap(new ThrowingSizeMap<>());
        multiset.add("remove", 256);

        assertTrue(multiset.retainAll(new HashMultiSet<>()));

        assertEquals(0, multiset.getCount("remove"));
        assertEquals(0, multiset.size());
    }

    @Test
    void keepsAllOccurrencesRegardlessOfRetainedCount() {
        final HashMultiSet<Object> multiset = new HashMultiSet<>();
        final HashMultiSet<Object> retained = new HashMultiSet<>();
        final Object[] kept = {null, "string", Integer.valueOf(7), Long.valueOf(8), Boolean.TRUE};
        final Object[] removed = {Byte.valueOf((byte) 9), Short.valueOf((short) 10), Character.valueOf('x'),
            Float.valueOf(Float.NaN), Double.valueOf(-0.0)};
        for (final Object key : kept) {
            multiset.add(key, 64);
            retained.add(key);
        }
        for (final Object key : removed) {
            multiset.add(key, 64);
        }

        assertTrue(multiset.retainAll(retained));

        assertEquals(320, multiset.size());
        for (final Object key : kept) {
            assertEquals(64, multiset.getCount(key));
        }
        for (final Object key : removed) {
            assertEquals(0, multiset.getCount(key));
        }
    }

    @Test
    void preservesDetachedEntriesAndOccurrenceIteratorState() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        multiset.add("remove", 256);
        final MultiSet.Entry<String> entry = multiset.entrySet().iterator().next();
        final Iterator<String> occurrences = multiset.iterator();
        assertEquals("remove", occurrences.next());

        assertTrue(multiset.retainAll(new HashMultiSet<>()));

        assertTrue(multiset.isEmpty());
        // Repeated iterator removal leaves the detached entry at its last copy.
        assertEquals(1, entry.getCount());
        // Iterator removals do not advance the parent's modification counter.
        assertEquals("remove", occurrences.next());
    }

    @Test
    void preservesDestinationSubclassIteratorCallbacks() {
        final IteratorMultiSet multiset = new IteratorMultiSet();
        multiset.add("remove", 256);

        assertTrue(multiset.retainAll(new HashMultiSet<>()));

        assertTrue(multiset.isEmpty());
        assertEquals(256, multiset.nextCalls);
        assertEquals(256, multiset.removeCalls);
    }

    @Test
    void preservesKeyCallbackFailureAndCompletedRemovals() {
        final HashCallbackKey key = new HashCallbackKey();
        final HashMultiSet<Object> multiset = new HashMultiSet<>();
        multiset.add(key, 256);
        final HashMultiSet<Object> retained = new HashMultiSet<>();
        retained.add("different");
        key.calls = 0;
        key.failAt = 5;

        assertSame(key.failure, assertThrows(IllegalStateException.class, () -> multiset.retainAll(retained)));

        assertEquals(5, key.calls);
        assertEquals(252, multiset.size());
        assertEquals(252, multiset.getCount(key));
    }

    @Test
    void preservesMembershipSubclassFailureAndCompletedRemovals() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        multiset.add("remove", 256);
        final ThrowingMembershipMultiSet retained = new ThrowingMembershipMultiSet();

        assertSame(retained.failure, assertThrows(IllegalStateException.class, () -> multiset.retainAll(retained)));

        assertEquals(5, retained.calls);
        assertEquals(252, multiset.getCount("remove"));
        assertEquals(252, multiset.size());
    }

    @Test
    void preservesOccurrencesRemovedBeforeEntryRemovalFails() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        final ThrowingRemovalMap<String> map = new ThrowingRemovalMap<>();
        multiset.setMap(map);
        multiset.add("remove", 256);
        final MultiSet.Entry<String> entry = multiset.entrySet().iterator().next();

        assertSame(map.failure, assertThrows(IllegalStateException.class, () -> multiset.retainAll(new HashMultiSet<>())));

        assertEquals(1, multiset.size());
        assertEquals(1, multiset.getCount("remove"));
        assertEquals(1, entry.getCount());
    }

    @Test
    void preservesNullAndSelfRetention() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        assertThrows(NullPointerException.class, () -> multiset.retainAll(null));
        multiset.add(null, 128);
        multiset.add("keep", 256);

        assertFalse(multiset.retainAll(multiset));
        assertThrows(NullPointerException.class, () -> multiset.retainAll(null));

        assertEquals(128, multiset.getCount(null));
        assertEquals(256, multiset.getCount("keep"));
        assertEquals(384, multiset.size());
    }

    @Test
    void retainsSmallAndMostlyDistinctCollections() {
        for (final int copies : new int[] {1, 7, 31}) {
            final HashMultiSet<String> multiset = new HashMultiSet<>();
            multiset.add("keep", copies);
            multiset.add("remove", copies);
            final HashMultiSet<String> retained = new HashMultiSet<>();
            retained.add("keep");

            assertTrue(multiset.retainAll(retained));
            assertFalse(multiset.retainAll(retained));

            assertEquals(copies, multiset.size());
            assertEquals(copies, multiset.getCount("keep"));
            assertEquals(0, multiset.getCount("remove"));
        }
        final HashMultiSet<Integer> distinct = new HashMultiSet<>();
        final HashMultiSet<Integer> retained = new HashMultiSet<>();
        for (int key = 0; key < 256; key++) {
            distinct.add(key);
            if (key < 128) {
                retained.add(key);
            }
        }
        assertTrue(distinct.retainAll(retained));
        assertEquals(128, distinct.size());
        assertEquals(retained, distinct);
    }

    @Test
    void retainsExactSizeAfterRemovingSaturatedCounts() {
        final HashMultiSet<String> multiset = new HashMultiSet<>();
        multiset.add("keep", Integer.MAX_VALUE);
        multiset.add("remove", Integer.MAX_VALUE);
        final HashMultiSet<String> retained = new HashMultiSet<>();
        retained.add("keep");

        assertTrue(multiset.retainAll(retained));

        assertEquals(Integer.MAX_VALUE, multiset.size());
        assertEquals(Integer.MAX_VALUE, multiset.getCount("keep"));
        assertEquals(0, multiset.getCount("remove"));
        multiset.remove("keep", Integer.MAX_VALUE - 7);
        assertEquals(7, multiset.size());
    }
}
