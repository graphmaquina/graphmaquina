package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.FlowKey;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** The keys under which the tests of this package put values in the flow of a call, and the values they watch there. */
final class FlowKeys {

    static final FlowKey<String> BATCH = FlowKey.of("batch", String.class);
    static final FlowKey<Integer> COUNT = FlowKey.of("count", Integer.class);
    /** A key whose values the log and the trail show. */
    static final FlowKey<String> NOTE = FlowKey.visible("note", String.class);
    /** The key equal to {@link #NOTE} whose values stay hidden. */
    static final FlowKey<String> HIDDEN_NOTE = FlowKey.of(NOTE.name(), String.class);
    static final FlowKey<Object> LARGE = FlowKey.of("large", Object.class);
    static final FlowKey<String> PARENT = FlowKey.of("parent", String.class);
    static final FlowKey<String> CHILD = FlowKey.of("child", String.class);
    static final FlowKey<String> RECOVERED = FlowKey.of("recovered", String.class);
    /** A list that a step of a cascade writes into, by reference. */
    @SuppressWarnings("rawtypes")
    static final FlowKey<List> LINES = FlowKey.of("lines", List.class);

    static final FlowKey<Odd> ODD = FlowKey.visible("odd", Odd.class);
    static final FlowKey<Counted> COUNTED = FlowKey.visible("counted", Counted.class);

    private FlowKeys() { }

    /** A value whose {@code toString()} throws. */
    static final class Odd {
        @Override
        public String toString() {
            throw new IllegalStateException("no text");
        }
    }

    /** A value that counts how many times it was printed. */
    static final class Counted {
        final AtomicInteger printed = new AtomicInteger();

        @Override
        public String toString() {
            printed.incrementAndGet();
            return "counted";
        }
    }
}
