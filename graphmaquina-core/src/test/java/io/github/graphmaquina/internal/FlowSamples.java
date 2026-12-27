package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.FlowKey;

/** The keys, the value and the refusal that the tests of the flows share. */
final class FlowSamples {

    static final FlowKey<String> BATCH = FlowKey.of("batch", String.class);
    static final FlowKey<Integer> COUNT = FlowKey.of("count", Integer.class);
    /** The value that most tests put under {@link #BATCH}. */
    static final String BATCH_ID = "b-1";
    static final String NULL_KEY = "key is marked non-null but is null";

    private FlowSamples() { }
}
