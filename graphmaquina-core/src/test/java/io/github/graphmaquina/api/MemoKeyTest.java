package io.github.graphmaquina.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** A memo key prints as the name it was created with. */
class MemoKeyTest {

    @Test
    void aKeyPrintsItsName() {
        assertEquals("credit check", MemoKey.named("credit check").toString());
    }
}
