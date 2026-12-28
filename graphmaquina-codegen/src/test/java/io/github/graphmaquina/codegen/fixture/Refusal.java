package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.api.RejectionReason;

/**
 * The rejection reasons of the machines of the fixtures, unless a test is about the enum itself. It is a class of the
 * test JVM, so the sources a test writes read it from their classpath.
 */
public enum Refusal implements RejectionReason { OUT_OF_ORDER, ALREADY_DONE }
