package io.github.graphmaquina.runtime;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The method of the context that a test cascades with, which prints as its name. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum CascadeCall {

    SINGLE(MethodName.CASCADE), ALL(MethodName.CASCADE_ALL);

    private final MethodName method;

    @Override
    public String toString() {
        return method.value();
    }
}
