package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.name.StateName;

/** The reason every identifier a state declares no edge for is refused with. */
public record StatePolicyModel(StateName state, ReasonConstant otherwise) { }
