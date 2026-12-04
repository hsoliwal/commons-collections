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
package org.apache.commons.collections4.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Checks the payload guard of the {@link CircularFifoQueue} membership compaction on boundary inputs.
 *
 * <p>{@code removeAll}/{@code retainAll} with an exact {@code HashSet} compact the ring in place only
 * when the queue holds at least 256 elements and every element is an exact {@code Integer},
 * {@code Long} or {@code String}; {@code value == null || value.getClass() != Integer.class &&
 * value.getClass() != Long.class && value.getClass() != String.class} hands the call to the
 * inherited {@code AbstractCollection} iterator path before any method of that element is called.</p>
 *
 * <p>Every case is a differential test against an {@link ArrayList} oracle: same survivors, return
 * value and ring state, and the ring keeps its start/end coordinates for later overflow.</p>
 *
 * <p>An element of any other type must not reach the compaction. A probe payload records each
 * {@code hashCode}/{@code equals} call together with the queue size it observes; its record must
 * equal the record of the same content in a queue subclass, which always takes the inherited path:
 * one query per element, made while earlier matches are already removed. A guard that let unknown
 * payloads through would query them before removing anything, and again in the compaction pass.
 * The opposite fault, a guard that also refused the three admitted types, cannot be observed
 * through the queue: for those types both paths run no user code and leave the same survivors, ring
 * coordinates and return value, so it would only cost throughput. This test does not claim to
 * detect it.</p>
 */
class CircularFifoQueueMembershipPayloadGuardTest {

    /** Admitted payload kinds plus non-admitted ones that must select the inherited path. */
    private static final String[] PAYLOADS = {"Integer", "Long", "String", "Short", "Double", "Character"};

    /** Probe ids stored in the membership set; each collides with the {@code Integer} and {@code Long} of that value. */
    private static final int[] MEMBER_PROBES = {3, 7};

    /** A payload outside the admitted types whose callbacks record the size of the queue holding it. */
    private static final class Probe {
        private final int id;
        private final Collection<?> owner;
        private final List<String> log;

        Probe(final int id, final Collection<?> owner, final List<String> log) {
            this.id = id;
            this.owner = owner;
            this.log = log;
        }

        @Override
        public boolean equals(final Object other) {
            log.add("equals(" + id + ", " + other + ") size=" + owner.size());
            return other instanceof Probe && ((Probe) other).id == id;
        }

        @Override
        public int hashCode() {
            log.add("hashCode(" + id + ") size=" + owner.size());
            return id;
        }

        @Override
        public String toString() {
            return "probe" + id;
        }
    }

    /** A subclass always takes the inherited iterator path; it is the reference for probe callbacks. */
    private static final class InheritedQueue extends CircularFifoQueue<Object> {
        private static final long serialVersionUID = 1L;

        InheritedQueue(final int capacity) {
            super(capacity);
        }
    }

    private static Object payload(final String kind, final int i) {
        switch (kind) {
            case "Integer":
                return Integer.valueOf(i % 97);
            case "Long":
                return Long.valueOf(i % 89);
            case "String":
                return "s" + i % 83;
            case "Short":
                return Short.valueOf((short) (i % 79));
            case "Double":
                return Double.valueOf(i % 73);
            default:
                return Character.valueOf((char) ('a' + i % 26));
        }
    }

    private static HashSet<Object> membership() {
        final HashSet<Object> members = new HashSet<>();
        for (int i = 0; i < 40; i++) {
            members.add(Integer.valueOf(i));
            members.add(Long.valueOf(i));
            members.add("s" + i);
        }
        members.add(Short.valueOf((short) 3));
        members.add(Double.valueOf(5));
        members.add(Character.valueOf('c'));
        return members;
    }

    private static List<Object> content(final int count, final String odd, final int oddAt) {
        final List<Object> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(payload(PAYLOADS[i % 3], i));
        }
        if (oddAt >= 0) {
            values.set(oddAt, payload(odd, oddAt));
        }
        return values;
    }

    /**
     * Fills a queue with {@code content} so that its ring does not start at slot 0: either 37 slots
     * were consumed first ({@code overflow == false}), or 37 elements were evicted by overflow.
     */
    private static <Q extends CircularFifoQueue<Object>> Q fill(final Q queue, final List<Object> content,
            final boolean overflow) {
        for (int i = 0; i < 37; i++) {
            queue.add("evicted" + i);
            if (!overflow) {
                queue.remove();
            }
        }
        for (final Object value : content) {
            queue.add(value);
        }
        return queue;
    }

    private static CircularFifoQueue<Object> queue(final int capacity, final List<Object> content,
            final boolean overflow) {
        return fill(new CircularFifoQueue<>(capacity), content, overflow);
    }

    /** Scalar content of {@code count} elements with probes owned by {@code queue} at {@code positions}. */
    private static List<Object> probedContent(final Collection<?> queue, final int count, final int[] positions,
            final List<String> log) {
        final List<Object> values = content(count, "Integer", -1);
        for (int k = 0; k < positions.length; k++) {
            // Alternate a probe that is a member with one that is not.
            values.set(positions[k], new Probe(k % 2 == 0 ? MEMBER_PROBES[k / 2 % 2] : 200 + k, queue, log));
        }
        return values;
    }

    private static int entries(final List<String> log, final String prefix) {
        int found = 0;
        for (final String entry : log) {
            if (entry.startsWith(prefix)) {
                found++;
            }
        }
        return found;
    }

    private static void assertSameRing(final CircularFifoQueue<Object> queue, final List<Object> expected,
            final int capacity, final String label) {
        assertEquals(expected, new ArrayList<>(queue), label);
        assertEquals(expected.size(), queue.size(), label);
        assertEquals(expected.size() == capacity, queue.isAtFullCapacity(), label);
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i), queue.get(i), label + " get(" + i + ")");
        }
        // Overflow afterwards: eviction order proves the start/end coordinates are intact.
        final ArrayDeque<Object> model = new ArrayDeque<>(expected);
        for (int i = 0; i < capacity + 5; i++) {
            final Object value = "tail" + i;
            queue.add(value);
            if (model.size() == capacity) {
                model.removeFirst();
            }
            model.addLast(value);
        }
        assertEquals(new ArrayList<>(model), new ArrayList<>(queue), label + " after overflow");
    }

    @Test
    void membershipFilterMatchesTheOracleOnBothSidesOfThePayloadGuard() {
        final HashSet<Object> members = membership();
        for (final int capacity : new int[] {255, 256, 300, 512}) {
            for (final int count : new int[] {255, 256, 257, capacity}) {
                if (count > capacity) {
                    continue;
                }
                for (final String odd : PAYLOADS) {
                    for (final int oddAt : new int[] {-1, 0, count / 2, count - 1}) {
                        for (final boolean overflow : new boolean[] {false, true}) {
                            if (overflow && count != capacity) {
                                continue;
                            }
                            for (final boolean retain : new boolean[] {false, true}) {
                                final String label = "capacity=" + capacity + " count=" + count + " odd=" + odd
                                        + "@" + oddAt + " overflow=" + overflow + " retain=" + retain;
                                final List<Object> expected = content(count, odd, oddAt);
                                final CircularFifoQueue<Object> queue = queue(capacity, expected, overflow);
                                assertEquals(expected, new ArrayList<>(queue), label + " setup");
                                final boolean expectedChange = retain ? expected.retainAll(members)
                                        : expected.removeAll(members);
                                final boolean actualChange = retain ? queue.retainAll(members) : queue.removeAll(members);
                                assertEquals(expectedChange, actualChange, label);
                                assertSameRing(queue, expected, capacity, label);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void unknownPayloadCallbacksObserveTheInheritedOneByOneRemoval() {
        final List<String> ignored = new ArrayList<>();
        final HashSet<Object> members = membership();
        for (final int id : MEMBER_PROBES) {
            members.add(new Probe(id, members, ignored));
        }
        for (final int count : new int[] {256, 300}) {
            final int[][] placements = {{0}, {count / 2}, {count - 1}, {1, count / 3, 2 * count / 3, count - 2}};
            for (final int[] positions : placements) {
                for (final boolean overflow : new boolean[] {false, true}) {
                    final int capacity = overflow ? count : count + 13;
                    for (final boolean retain : new boolean[] {false, true}) {
                        final String label = "count=" + count + " probes=" + positions.length + "@" + positions[0]
                                + " overflow=" + overflow + " retain=" + retain;
                        final List<String> actualLog = new ArrayList<>();
                        final List<String> inheritedLog = new ArrayList<>();
                        final CircularFifoQueue<Object> actual = new CircularFifoQueue<>(capacity);
                        final InheritedQueue inherited = new InheritedQueue(capacity);
                        fill(actual, probedContent(actual, count, positions, actualLog), overflow);
                        fill(inherited, probedContent(inherited, count, positions, inheritedLog), overflow);
                        final boolean inheritedChange = retain ? inherited.retainAll(members)
                                : inherited.removeAll(members);
                        final boolean actualChange = retain ? actual.retainAll(members) : actual.removeAll(members);
                        final List<String> actualCalls = new ArrayList<>(actualLog);
                        assertEquals(inheritedLog, actualCalls, label + " probe callbacks");
                        assertEquals(positions.length, entries(actualCalls, "hashCode("), label + " one query per probe");
                        assertEquals(inheritedChange, actualChange, label);
                        // toString runs no probe callback, so the survivors compare without touching the logs.
                        assertEquals(inherited.toString(), actual.toString(), label + " survivors");
                        assertEquals(inherited.size(), actual.size(), label);
                        assertEquals(inherited.isAtFullCapacity(), actual.isAtFullCapacity(), label);
                    }
                }
            }
        }
    }

    @Test
    void membershipFilterWithNoMatchesReportsNoChangeAcrossTheCountBoundary() {
        final HashSet<Object> none = new HashSet<>();
        none.add("absent");
        for (final int count : new int[] {255, 256}) {
            final List<Object> expected = content(count, "Integer", -1);
            final CircularFifoQueue<Object> queue = queue(count, expected, true);
            assertFalse(queue.removeAll(none), "count=" + count);
            assertSameRing(queue, expected, count, "removeAll none count=" + count);
        }
    }
}
