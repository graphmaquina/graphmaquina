package io.github.graphmaquina.test.fixtures;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * What the library writes as the reason of a terminal state that declares no policy, for the two terminal states of
 * the fixture machines.
 */
@Getter
@RequiredArgsConstructor
public enum TerminalText {

    DONE("terminal state DONE accepts no transitions"),
    FAILED("terminal state FAILED accepts no transitions");

    private final String text;
}
