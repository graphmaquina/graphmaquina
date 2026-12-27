package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

/** The members of a published index, {@code exports.json}, that the tests read. */
@RequiredArgsConstructor
enum IndexMember {

    MODEL("model"),
    GRAPHS("graphs"),
    FACADE("facade"),
    TRANSITION_TYPE("transitionType"),
    TRANSITIONS("transitions"),
    SYMBOLS("symbols"),
    QUALIFIED_NAME("qualifiedName");

    private final String spelling;

    @Override
    public String toString() {
        return spelling;
    }
}
