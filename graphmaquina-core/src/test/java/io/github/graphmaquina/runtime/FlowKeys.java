package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.SharedTexts.UNPRINTABLE;

import io.github.graphmaquina.api.FlowKey;
import io.github.graphmaquina.fixtures.FlowSamples;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** The keys under which the tests of this package put values in the flow of a call, and the values they watch there. */
final class FlowKeys {

    /** The key equal to {@link FlowSamples#HIDDEN_NOTE} whose values the log and the trail show. */
    static final FlowKey<String> NOTE = FlowKey.visible(FlowSamples.HIDDEN_NOTE.name(), String.class);
    static final FlowKey<Object> LARGE = FlowKey.of("large", Object.class);
    static final FlowKey<String> PARENT = FlowKey.of("parent", String.class);
    static final FlowKey<String> CHILD = FlowKey.of("child", String.class);
    static final FlowKey<String> RECOVERED = FlowKey.of("recovered", String.class);
    /** What the step of the parent, the step of the child and the recovery put under their keys. */
    static final String PARENT_TEXT = "p";
    static final String CHILD_TEXT = "c";
    static final String RECOVERED_TEXT = "r-1";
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
            throw new IllegalStateException(UNPRINTABLE);
        }
    }

    /** A value that counts how many times it was printed. */
    static final class Counted {
        final AtomicInteger printed = new AtomicInteger();

        @Override
        public String toString() {
            printed.incrementAndGet();
            return COUNTED.name();
        }
    }
}
