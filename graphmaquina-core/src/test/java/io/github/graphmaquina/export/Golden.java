package io.github.graphmaquina.export;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;

/** The drawings checked in under {@code golden} in the test resources, each with the name of its file. */
@RequiredArgsConstructor
enum Golden {

    ORDER("order.dot"),
    SUBMACHINE_ONE_NODE("submachine-one-node.dot"),
    SUBMACHINE_SHARED_CHILD("submachine-shared-child.dot"),
    SUBMACHINE_NESTED("submachine-nested.dot");

    private final String fileName;

    String read() throws IOException {
        try (InputStream in = Golden.class.getResourceAsStream("/golden/" + fileName)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
