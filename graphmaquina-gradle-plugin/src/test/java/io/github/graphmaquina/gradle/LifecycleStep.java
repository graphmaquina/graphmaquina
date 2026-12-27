package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The steps one compilation runs the generator for, by the names the generator's command line takes. Each is written
 * out here, never taken from the plugin that runs it.
 */
@Getter
@RequiredArgsConstructor
enum LifecycleStep {

    GENERATE("generate"),
    PREPARE_COMPILE("prepare-compile"),
    COMPLETE_COMPILE("complete-compile");

    private final String operation;
}
