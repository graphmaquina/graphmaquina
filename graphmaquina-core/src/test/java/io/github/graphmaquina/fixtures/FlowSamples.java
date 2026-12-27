package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.FlowKey;

/** The keys, the value and the refusal that the tests of the flows share. */
public final class FlowSamples {

    public static final FlowKey<String> BATCH = FlowKey.of("batch", String.class);
    public static final FlowKey<Integer> COUNT = FlowKey.of("count", Integer.class);
    /** The value that most tests put under {@link #BATCH}. */
    public static final String BATCH_ID = "b-1";
    /** The line that a step adds to the list it keeps in the flow. */
    public static final String RESERVED = "reserved";
    public static final String NULL_KEY = "key is marked non-null but is null";

    private FlowSamples() { }
}
