package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.FlowSamples.BATCH;
import static io.github.graphmaquina.fixtures.FlowSamples.BATCH_ID;
import static io.github.graphmaquina.fixtures.FlowSamples.SECOND_BATCH;
import static io.github.graphmaquina.fixtures.Thrown.describe;
import static io.github.graphmaquina.fixtures.Thrown.thrownBy;

import io.github.graphmaquina.api.FlowContext;
import io.github.graphmaquina.api.FlowView;
import io.github.graphmaquina.fixtures.Doc;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** What a callback can do with the flow of its context, each of which runs the context's own check first. */
enum FlowOperation {
    /** Asking the context for its flow. */
    FLOW,
    GET, KEYS, ENTITY, ENTITY_OF_A_CLASS, TRAIL, PUT, REMOVE;

    /** What {@code Thrown.describe} says of each operation once the call of its context ended. */
    static final String STALE =
            "StaleContextException: the context of Doc/DocStatus is no longer valid: the transaction ended";

    /** What a get and each write of {@code flow} answer to a null key, and a put to a null value too. */
    static List<String> refusedNulls(FlowContext flow) {
        return List.of("get: " + describe(thrownBy(() -> flow.get(null))),
                "put key: " + describe(thrownBy(() -> flow.put(null, BATCH_ID))),
                "put value: " + describe(thrownBy(() -> flow.put(BATCH, null))),
                "remove: " + describe(thrownBy(() -> flow.remove(null))));
    }

    /** What {@code flow} holds, by its keys. */
    static String keysOf(FlowContext flow) {
        return "keys: " + flow.keys();
    }

    /** Every operation of {@code flow}: its five reads, and its two writes when it is writable. */
    static Map<FlowOperation, Runnable> on(FlowView flow) {
        Map<FlowOperation, Runnable> operations = new EnumMap<>(FlowOperation.class);
        operations.put(GET, () -> flow.get(BATCH));
        operations.put(KEYS, flow::keys);
        operations.put(ENTITY, flow::entity);
        operations.put(ENTITY_OF_A_CLASS, () -> flow.entity(Doc.class));
        operations.put(TRAIL, flow::trail);
        if (flow instanceof FlowContext writable) {
            operations.put(PUT, () -> writable.put(BATCH, SECOND_BATCH));
            operations.put(REMOVE, () -> writable.remove(BATCH));
        }
        return operations;
    }

    /** Each of {@code operations}, mapped to the same {@code text}. */
    static Map<FlowOperation, String> each(Collection<FlowOperation> operations, String text) {
        Map<FlowOperation, String> expected = new EnumMap<>(FlowOperation.class);
        for (FlowOperation operation : operations) {
            expected.put(operation, text);
        }
        return expected;
    }
}
