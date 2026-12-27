package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The members of a published index, {@code exports.json}, that the tests read. */
@Getter
@RequiredArgsConstructor
enum IndexField {

    MODEL("model"),
    GRAPHS("graphs"),
    FACADE("facade"),
    ORIGIN("origin"),
    PATH("path"),
    SYMBOLS("symbols"),
    QUALIFIED_NAME("qualifiedName");

    private final String key;
}
