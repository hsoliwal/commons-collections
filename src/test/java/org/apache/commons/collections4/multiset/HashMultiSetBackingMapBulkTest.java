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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.AbstractSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Tests callbacks on maps installed through the protected map setter. */
class HashMultiSetBackingMapBulkTest {

    private static final class GetCallbackMap extends HashMap<String, AbstractMapMultiSet.MutableInteger> {
        private static final long serialVersionUID = 1L;
        private final IllegalStateException failure = new IllegalStateException("get callback");
        private int calls;
        private int failAt;

        @Override
        public AbstractMapMultiSet.MutableInteger get(final Object key) {
            if (++calls == failAt) {
                throw failure;
            }
            return super.get(key);
        }
    }

    private static final class KeyCallbackMap extends HashMap<String, AbstractMapMultiSet.MutableInteger> {
        private static final long serialVersionUID = 1L;
        private final IllegalStateException failure = new IllegalStateException("entry key callback");
        private int calls;

        @Override
        public Set<Map.Entry<String, AbstractMapMultiSet.MutableInteger>> entrySet() {
            final Set<Map.Entry<String, AbstractMapMultiSet.MutableInteger>> entries = super.entrySet();
            return new AbstractSet<Map.Entry<String, AbstractMapMultiSet.MutableInteger>>() {
                @Override
                public Iterator<Map.Entry<String, AbstractMapMultiSet.MutableInteger>> iterator() {
                    final Iterator<Map.Entry<String, AbstractMapMultiSet.MutableInteger>> delegate = entries.iterator();
                    return new Iterator<Map.Entry<String, AbstractMapMultiSet.MutableInteger>>() {
                        @Override
                        public boolean hasNext() {
                            return delegate.hasNext();
                        }

                        @Override
                        public Map.Entry<String, AbstractMapMultiSet.MutableInteger> next() {
                            final Map.Entry<String, AbstractMapMultiSet.MutableInteger> entry = delegate.next();
                            return new Map.Entry<String, AbstractMapMultiSet.MutableInteger>() {
                                @Override
                                public String getKey() {
                                    if (++calls == 5) {
                                        throw failure;
                                    }
                                    return entry.getKey();
                                }

                                @Override
                                public AbstractMapMultiSet.MutableInteger getValue() {
                                    return entry.getValue();
                                }

                                @Override
                                public AbstractMapMultiSet.MutableInteger setValue(final AbstractMapMultiSet.MutableInteger value) {
                                    return entry.setValue(value);
                                }
                            };
                        }

                        @Override
                        public void remove() {
                            delegate.remove();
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

    private static final class ThrowingSizeMap extends HashMap<String, AbstractMapMultiSet.MutableInteger> {
        private static final long serialVersionUID = 1L;

        @Override
        public int size() {
            throw new IllegalStateException("size callback");
        }
    }

    @Test
    void preservesAddAllDestinationGetFailureAndCompletedAdds() {
        final HashMultiSet<String> destination = new HashMultiSet<>();
        final GetCallbackMap map = new GetCallbackMap();
        destination.setMap(map);
        map.failAt = 5;
        final HashMultiSet<String> source = new HashMultiSet<>();
        source.add("value", 256);

        assertSame(map.failure, assertThrows(IllegalStateException.class, () -> destination.addAll(source)));

        assertEquals(5, map.calls);
        assertEquals(4, destination.size());
        assertEquals(4, destination.getCount("value"));
        assertEquals(256, source.size());
    }

    @Test
    void preservesAddAllSourceKeyFailureAndCompletedAdds() {
        final HashMultiSet<String> source = new HashMultiSet<>();
        final KeyCallbackMap map = new KeyCallbackMap();
        source.setMap(map);
        source.add("value", 256);
        final HashMultiSet<String> destination = new HashMultiSet<>();

        assertSame(map.failure, assertThrows(IllegalStateException.class, () -> destination.addAll(source)));

        assertEquals(5, map.calls);
        assertEquals(4, destination.size());
        assertEquals(4, destination.getCount("value"));
        assertEquals(256, source.size());
    }

    @Test
    void doesNotCallSourceMapSizeDuringAddAll() {
        final HashMultiSet<String> source = new HashMultiSet<>();
        source.setMap(new ThrowingSizeMap());
        source.add("value", 256);
        final HashMultiSet<String> destination = new HashMultiSet<>();

        assertTrue(destination.addAll(source));

        assertEquals(256, destination.size());
        assertEquals(256, destination.getCount("value"));
        assertEquals(256, source.size());
    }

    @Test
    void preservesRemoveAllDestinationGetFailureAndCompletedRemovals() {
        final HashMultiSet<String> destination = new HashMultiSet<>();
        final GetCallbackMap map = new GetCallbackMap();
        destination.setMap(map);
        destination.add("value", 256);
        map.calls = 0;
        map.failAt = 5;
        final HashMultiSet<String> source = new HashMultiSet<>();
        source.add("value", 256);

        assertSame(map.failure, assertThrows(IllegalStateException.class, () -> destination.removeAll(source)));

        assertEquals(5, map.calls);
        assertEquals(0, destination.size());
        assertEquals(0, destination.getCount("value"));
        assertEquals(256, source.size());
    }

    @Test
    void preservesRemoveAllSourceKeyFailureAndCompletedRemovals() {
        final HashMultiSet<String> source = new HashMultiSet<>();
        final KeyCallbackMap map = new KeyCallbackMap();
        source.setMap(map);
        source.add("value", 256);
        final HashMultiSet<String> destination = new HashMultiSet<>();
        destination.add("value", 256);

        assertSame(map.failure, assertThrows(IllegalStateException.class, () -> destination.removeAll(source)));

        assertEquals(5, map.calls);
        assertEquals(0, destination.size());
        assertEquals(0, destination.getCount("value"));
        assertEquals(256, source.size());
    }

    @Test
    void doesNotCallSourceMapSizeDuringRemoveAll() {
        final HashMultiSet<String> source = new HashMultiSet<>();
        source.setMap(new ThrowingSizeMap());
        source.add("value", 256);
        final HashMultiSet<String> destination = new HashMultiSet<>();
        destination.add("value", 256);

        assertTrue(destination.removeAll(source));

        assertEquals(0, destination.size());
        assertEquals(0, destination.getCount("value"));
        assertEquals(256, source.size());
    }
}
