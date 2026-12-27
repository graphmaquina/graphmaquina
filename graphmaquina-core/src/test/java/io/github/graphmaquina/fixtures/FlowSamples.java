package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.FlowKey;

/** The keys, the values and the refusal that the tests of the flows share. */
public final class FlowSamples {

    public static final FlowKey<String> BATCH = FlowKey.of("batch", String.class);
    public static final FlowKey<Integer> COUNT = FlowKey.of("count", Integer.class);
    /** The value that most tests put under {@link #BATCH}. */
    public static final String BATCH_ID = "b-1";
    /** Another value for {@link #BATCH}, where a test writes two. */
    public static final String SECOND_BATCH = "b-2";
    /** The key of a note, whose values neither the log nor the trail show. */
    public static final FlowKey<String> HIDDEN_NOTE = FlowKey.of("note", String.class);
    /** The value that most tests put under the key of a note. */
    public static final String NOTE_TEXT = "n-1";
    /** The line that a step adds to the list it keeps in the flow. */
    public static final String RESERVED = "reserved";
    /** The key of a value that cannot be printed. */
    public static final FlowKey<Odd> ODD = FlowKey.visible("odd", Odd.class);
    public static final String NULL_KEY = "key is marked non-null but is null";

    private FlowSamples() { }

    /** A value, or an entity, whose {@code toString()} throws. */
    public static final class Odd {
        @Override
        public String toString() {
            throw new IllegalStateException(SharedTexts.UNPRINTABLE);
        }
    }
}
