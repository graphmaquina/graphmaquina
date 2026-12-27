package io.github.graphmaquina.processor;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Whether a member a fixture declares belongs to an instance of its class or to the class itself. */
@Getter
@RequiredArgsConstructor
enum Membership {

    INSTANCE(""),
    STATIC("static ");

    /** What the declaration of the member says between {@code public} and the rest of it. */
    private final String modifier;
}
