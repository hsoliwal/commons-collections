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
package org.apache.commons.collections4.iterators;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/** Verifies iterator dispatch, cursor state, and reflective array failure compatibility. */
class ArrayIteratorCompatibilityTest {

    private interface SpecializedBulk extends Iterator<String> {
        List<String> events();

        @Override
        default void forEachRemaining(final Consumer<? super String> action) {
            events().add("specialized default");
            Iterator.super.forEachRemaining(action);
        }
    }

    private static final class SpecializedForward extends ArrayIterator<String> implements SpecializedBulk {
        private final List<String> events = new ArrayList<>();

        SpecializedForward() {
            super(new String[] {"array value"});
        }

        @Override
        public List<String> events() {
            return events;
        }
    }

    private static final class SpecializedList extends ArrayListIterator<String> implements SpecializedBulk {
        private final List<String> events = new ArrayList<>();

        SpecializedList() {
            super(new String[] {"array value"});
        }

        @Override
        public List<String> events() {
            return events;
        }
    }

    private static final class ForwardSubclass extends ArrayIterator<Object> {
        private int hasNextCalls;
        private int nextCalls;

        ForwardSubclass(final Object array) {
            this(array, 0, Array.getLength(array));
        }

        ForwardSubclass(final Object array, final int start, final int end) {
            super(array, start, end);
        }

        @Override
        protected void checkBound(final int bound, final int length, final String type) {
            // Existing subclasses can admit positions outside constructor bounds.
        }

        @Override
        public boolean hasNext() {
            hasNextCalls++;
            return super.hasNext();
        }

        @Override
        public Object next() {
            nextCalls++;
            return "view:" + super.next();
        }
    }

    private static final class ListSubclass extends ArrayListIterator<Object> {
        private int hasNextCalls;
        private int nextCalls;

        ListSubclass(final Object array, final int start, final int end) {
            super(array, start, end);
        }

        @Override
        protected void checkBound(final int bound, final int length, final String type) {
            // Existing subclasses can admit positions outside constructor bounds.
        }

        @Override
        public boolean hasNext() {
            hasNextCalls++;
            return super.hasNext();
        }

        @Override
        public Object next() {
            nextCalls++;
            return "view:" + super.next();
        }
    }

    private static Object[] arrays() {
        return new Object[] {
            new Object[] {1, null, "x", 2, null},
            new String[] {"a", null, "b", "c", "d"},
            new Number[] {1, null, 2L, 3.0, (byte) 4},
            new int[][] {new int[] {1}, null, new int[] {2}, null, new int[] {3}},
            new boolean[] {true, false, false, true, true},
            new byte[] {Byte.MIN_VALUE, -1, 0, 1, Byte.MAX_VALUE},
            new short[] {Short.MIN_VALUE, -1, 0, 1, Short.MAX_VALUE},
            new char[] {0, 1, 'a', 'Z', Character.MAX_VALUE},
            new int[] {7, 7, 777, 777, -1},
            new long[] {7, 7, 777, 777, -1},
            new float[] {0, -0.0f, 1, Float.NaN, Float.POSITIVE_INFINITY},
            new double[] {0, -0.0d, 1, Double.NaN, Double.POSITIVE_INFINITY}
        };
    }

    private static String outcome(final Runnable operation, final RuntimeException sentinel) {
        try {
            operation.run();
            return "OK";
        } catch (final RuntimeException failure) {
            return failure == sentinel ? "SENTINEL" : failure.getClass().getName() + ":" + failure.getMessage();
        }
    }

    private static <E> void serial(final Iterator<E> iterator, final Consumer<? super E> action) {
        Objects.requireNonNull(action);
        while (iterator.hasNext()) {
            action.accept(iterator.next());
        }
    }

    private static String show(final Object value) {
        return Arrays.deepToString(new Object[] {value});
    }

    private static String trace(final Object input, final int start, final int end, final int event,
            final int operation, final boolean list, final boolean bulk) {
        final int length = Array.getLength(input);
        final Object data = Array.newInstance(input.getClass().getComponentType(), length);
        System.arraycopy(input, 0, data, 0, length);
        final ArrayIterator<Object> iterator = list ? new ArrayListIterator<>(data, start, end)
                : new ArrayIterator<>(data, start, end);
        final List<String> seen = new ArrayList<>();
        final List<String> nested = new ArrayList<>();
        final List<Object> identities = new ArrayList<>();
        final RuntimeException stop = new IllegalStateException("callback sentinel");
        final Consumer<Object> action = value -> {
            seen.add(show(value));
            identities.add(value);
            if (seen.size() > length * 3 + 2) {
                throw stop;
            }
            if (seen.size() == event) {
                callback(iterator, data, end, operation, list, bulk, nested, stop);
            }
        };
        final String result = outcome(() -> traverse(iterator, action, bulk), stop);
        final List<Boolean> repeatedIdentity = new ArrayList<>();
        for (int i = 1; i < identities.size(); i++) {
            repeatedIdentity.add(identities.get(i) == identities.get(i - 1));
        }
        final String setResult = list
                ? outcome(() -> ((ArrayListIterator<?>) iterator).set(null), stop) : "N/A";
        return result + ":" + seen + ":" + nested + ":" + repeatedIdentity
                + ":" + iterator.index + ":" + setResult + ":" + show(data);
    }

    private static void callback(final ArrayIterator<Object> iterator, final Object data, final int end,
            final int operation, final boolean list, final boolean bulk, final List<String> nested,
            final RuntimeException stop) {
        switch (operation) {
        case 0:
            break;
        case 1:
            iterator.reset();
            break;
        case 2:
            iterator.next();
            break;
        case 3:
            if (list) {
                ((ArrayListIterator<?>) iterator).previous();
            }
            break;
        case 4:
            throw stop;
        case 5:
            if (data instanceof Object[]) {
                ((Object[]) data)[end - 1] = null;
            }
            break;
        case 6:
            iterator.index = -1;
            break;
        case 7:
            iterator.index = Array.getLength(data);
            break;
        case 8:
            if (list) {
                ((ArrayListIterator<?>) iterator).set(null);
            }
            break;
        default:
            traverse(iterator, value -> nested.add(show(value)), bulk);
            break;
        }
    }

    private static <E> void traverse(final Iterator<E> iterator, final Consumer<? super E> action,
            final boolean bulk) {
        if (bulk) {
            iterator.forEachRemaining(action);
        } else {
            serial(iterator, action);
        }
    }

    @Test
    void callbackCursorChangesMatchRepeatedNextAcrossAllArrayKindsAndSlices() {
        for (final Object input : arrays()) {
            for (int start = 0; start <= 5; start++) {
                for (int end = start; end <= 5; end++) {
                    for (final int event : new int[] {1, 2, 4}) {
                        for (int operation = 0; operation < 10; operation++) {
                            for (final boolean list : new boolean[] {false, true}) {
                                final String context = input.getClass().getName() + " start=" + start
                                        + " end=" + end + " event=" + event
                                        + " operation=" + operation + " list=" + list;
                                assertEquals(trace(input, start, end, event, operation, list, false),
                                        trace(input, start, end, event, operation, list, true), context);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void callbackFailurePublishesTheConsumedPositionAndPreservesTheException() {
        for (final boolean list : new boolean[] {false, true}) {
            final Object first = new Object();
            final Object second = new Object();
            final Object third = new Object();
            final Object[] data = {first, second, third};
            final ArrayIterator<Object> iterator = list ? new ArrayListIterator<>(data) : new ArrayIterator<>(data);
            final RuntimeException stop = new IllegalArgumentException("callback sentinel");
            final List<Object> seen = new ArrayList<>();
            assertSame(stop, assertThrows(RuntimeException.class, () -> iterator.forEachRemaining(value -> {
                seen.add(value);
                assertEquals(seen.size(), iterator.index);
                if (value == second) {
                    throw stop;
                }
            })));
            assertEquals(Arrays.asList(first, second), seen);
            assertEquals(2, iterator.index);
            if (list) {
                final ArrayListIterator<Object> listIterator = (ArrayListIterator<Object>) iterator;
                listIterator.set("replacement");
                assertEquals("replacement", data[1]);
                assertEquals(2, listIterator.nextIndex());
                assertEquals(1, listIterator.previousIndex());
            }
            assertSame(third, iterator.next());
        }
    }

    @Test
    void exactOwnersPreserveReferenceIdentityAndSliceOrder() {
        final Object first = new Object();
        final Object second = new Object();
        final Object[] data = {"outside", first, null, second, "outside"};
        for (final ArrayIterator<Object> iterator : Arrays.asList(
                new ArrayIterator<>(data, 1, 4), new ArrayListIterator<>(data, 1, 4))) {
            final List<Object> seen = new ArrayList<>();
            iterator.forEachRemaining(seen::add);
            assertEquals(3, seen.size());
            assertSame(first, seen.get(0));
            assertSame(null, seen.get(1));
            assertSame(second, seen.get(2));
            assertFalse(iterator.hasNext());
        }
    }

    @Test
    void listCallbackCanSetEachConsumedElement() {
        final String[] data = {"outside", "a", "b", "outside"};
        final ArrayListIterator<String> iterator = new ArrayListIterator<>(data, 1, 3);
        iterator.forEachRemaining(value -> iterator.set(value.toUpperCase(java.util.Locale.ROOT)));
        assertEquals(Arrays.asList("outside", "A", "B", "outside"), Arrays.asList(data));
        assertEquals("B", iterator.previous());
        iterator.set("last");
        assertEquals("last", data[2]);
    }

    @Test
    void noOpAndEmptyTraversalRetainListSetState() {
        final Object[] data = {"a", "b"};
        final ArrayListIterator<Object> iterator = new ArrayListIterator<>(data);
        iterator.forEachRemaining(value -> { });
        assertEquals(2, iterator.nextIndex());
        iterator.forEachRemaining(value -> {
            throw new AssertionError("exhausted iterator");
        });
        iterator.set("changed");
        assertEquals("changed", data[1]);
        iterator.reset();
        assertThrows(IllegalStateException.class, () -> iterator.set("invalid"));
        final ArrayListIterator<Object> empty = new ArrayListIterator<>(data, 1, 1);
        empty.forEachRemaining(value -> {
            throw new AssertionError("empty slice");
        });
        assertThrows(IllegalStateException.class, () -> empty.set("invalid"));
    }

    @Test
    void nullActionsFailBeforeSubclassProtocolOrCursorChanges() {
        for (final Object source : arrays()) {
            final ForwardSubclass forward = new ForwardSubclass(source);
            final ListSubclass list = new ListSubclass(source, 0, Array.getLength(source));
            for (final ArrayIterator<Object> iterator : Arrays.asList(forward, list,
                    new ArrayIterator<>(source, 0, 0), new ArrayListIterator<>(source, 0, 0))) {
                assertThrows(NullPointerException.class, () -> iterator.forEachRemaining(null));
                assertEquals(0, iterator.index);
            }
            assertEquals(0, forward.hasNextCalls);
            assertEquals(0, forward.nextCalls);
            assertEquals(0, list.hasNextCalls);
            assertEquals(0, list.nextCalls);
        }
    }

    @Test
    void packageAdmittedInvalidPositionsKeepReflectiveFailureAndState() {
        for (final Object source : arrays()) {
            for (final int position : new int[] {-2, -1, Integer.MIN_VALUE}) {
                for (final ArrayIterator<Object> iterator : Arrays.asList(
                        new ArrayIterator<>(source), new ArrayListIterator<>(source))) {
                    iterator.index = position;
                    final String expected = outcome(() -> Array.get(source, position), null);
                    assertEquals(expected, outcome(() -> iterator.forEachRemaining(value -> {
                        throw new AssertionError("invalid element reached callback");
                    }), null));
                    assertEquals(position + 1, iterator.index);
                    if (iterator instanceof ArrayListIterator) {
                        final String setExpected = position == -1
                                ? "java.lang.IllegalStateException:must call next() or previous() before a call to set()"
                                : outcome(() -> Array.set(source, position, null), null);
                        assertEquals(setExpected,
                                outcome(() -> ((ArrayListIterator<?>) iterator).set(null), null));
                    }
                }
            }
        }
    }

    @Test
    void subclassesKeepVirtualHasNextAndNextForReferenceAndPrimitiveArrays() {
        for (final Object source : new Object[] {new Object[] {1, 2, 3}, new int[] {1, 2, 3}}) {
            final ForwardSubclass forward = new ForwardSubclass(source);
            final ListSubclass list = new ListSubclass(source, 0, 3);
            for (final ArrayIterator<Object> iterator : Arrays.asList(forward, list)) {
                final List<Object> seen = new ArrayList<>();
                iterator.forEachRemaining(seen::add);
                assertEquals(Arrays.asList("view:1", "view:2", "view:3"), seen);
            }
            assertEquals(7, forward.hasNextCalls);
            assertEquals(3, forward.nextCalls);
            assertEquals(7, list.hasNextCalls);
            assertEquals(3, list.nextCalls);
        }
    }

    @Test
    void subclassBoundsOverrideRetainsFailureAfterItsVisitedPrefix() {
        for (final Object source : new Object[] {new Object[] {1, 2, 3}, new int[] {1, 2, 3}}) {
            final ListSubclass iterator = new ListSubclass(source, 1, 4);
            final List<Object> seen = new ArrayList<>();
            final String expectedFailure = outcome(() -> Array.get(source, 3), null);
            assertEquals(expectedFailure, outcome(() -> iterator.forEachRemaining(seen::add), null));
            assertEquals(Arrays.asList("view:2", "view:3"), seen);
            assertEquals(4, iterator.index);
            assertEquals(6, iterator.hasNextCalls);
            assertEquals(3, iterator.nextCalls);
        }
    }

    @Test
    void subclassAdmittedPositiveBoundsKeepReflectiveNextFailure() {
        for (final Object source : arrays()) {
            final int length = Array.getLength(source);
            final String expected = outcome(() -> Array.get(source, length), null);
            for (final ArrayIterator<Object> iterator : Arrays.asList(
                    new ForwardSubclass(source, length, length + 1),
                    new ListSubclass(source, length, length + 1))) {
                assertEquals(expected, outcome(iterator::next, null), source.getClass().getName());
                assertEquals(length + 1, iterator.index);
            }
        }
    }

    @Test
    void subclassAdmittedPositiveBoundsKeepReflectivePreviousFailure() {
        for (final Object source : arrays()) {
            final int length = Array.getLength(source);
            final ListSubclass iterator = new ListSubclass(source, 0, length + 1);
            iterator.index = length + 1;
            final String expected = outcome(() -> Array.get(source, length), null);
            assertEquals(expected, outcome(iterator::previous, null), source.getClass().getName());
            assertEquals(length, iterator.index);
        }
    }

    @Test
    void subclassAdmittedPositiveBoundsKeepReflectiveSetFailure() {
        for (final Object source : arrays()) {
            final int length = Array.getLength(source);
            final Object replacement = Array.get(source, 0);
            final ListSubclass iterator = new ListSubclass(source, length, length + 1);
            assertThrows(ArrayIndexOutOfBoundsException.class, iterator::next);
            final String expected = outcome(() -> Array.set(source, length, replacement), null);
            assertEquals(expected, outcome(() -> iterator.set(replacement), null), source.getClass().getName());
            assertEquals(length + 1, iterator.index);
        }
    }

    @Test
    void specializedInterfaceDefaultRemainsVisibleOnBothIteratorSubclasses() {
        for (final SpecializedBulk iterator : Arrays.asList(new SpecializedForward(), new SpecializedList())) {
            iterator.forEachRemaining(iterator.events()::add);
            assertEquals(Arrays.asList("specialized default", "array value"), iterator.events());
        }
    }

    @Test
    void referenceWritesMatchReflectionForCovariantInterfaceAndMultidimensionalArrays() {
        final Runnable runnable = () -> { };
        final Object[][] sources = {
            new Object[] {"old", null}, new String[] {"old", null},
            new Number[] {1, null}, new CharSequence[] {"old", new StringBuilder("old")},
            new Runnable[] {runnable, null}, new int[][] {new int[] {1}, null},
            new Object[][] {new Object[] {"old"}, null}, new String[][] {new String[] {"old"}, null}
        };
        final Object[] replacements = {null, "text", new StringBuilder("mutable"), 1, 2.0,
            new int[] {3}, new String[] {"row"}, new Object[] {"row"}, new Object(), runnable};
        for (final Object[] source : sources) {
            for (final Object replacement : replacements) {
                final Object[] expected = source.clone();
                final Object[] actual = source.clone();
                final ArrayListIterator<Object> iterator = new ArrayListIterator<>(actual);
                iterator.next();
                final String expectedResult = outcome(() -> Array.set(expected, 0, replacement), null);
                assertEquals(expectedResult, outcome(() -> iterator.set(replacement), null),
                        source.getClass().getName());
                assertArrayEquals(expected, actual);
                assertEquals(1, iterator.nextIndex());
                if ("OK".equals(expectedResult)) {
                    assertSame(replacement, actual[0]);
                }
            }
        }
    }

    @Test
    void referenceSetAfterPreviousPreservesSliceAndRepeatedSetState() {
        final String[] values = {"before", "original", "after"};
        final ArrayListIterator<String> iterator = new ArrayListIterator<>(values, 1, 2);
        assertEquals("original", iterator.next());
        iterator.set("first");
        iterator.set("second");
        assertEquals("second", iterator.previous());
        iterator.set(null);
        assertArrayEquals(new String[] {"before", null, "after"}, values);
        assertEquals(0, iterator.nextIndex());
    }

    @Test
    void invalidReferencePositionsPreserveReflectiveFailureOrdering() {
        for (final Object replacement : new Object[] {null, "valid", new Object(), new int[] {1}}) {
            for (final int position : new int[] {-2, 1, 2}) {
                final String[] values = {"unchanged"};
                final ListSubclass iterator = new ListSubclass(values, position, position + 1);
                assertThrows(ArrayIndexOutOfBoundsException.class, iterator::next);
                final String expected = outcome(() -> Array.set(values, position, replacement), null);
                assertEquals(expected, outcome(() -> iterator.set(replacement), null));
                assertArrayEquals(new String[] {"unchanged"}, values);
                assertEquals(position + 1, iterator.index);
            }
        }
    }
}
