package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;

/** One identifier a state refuses, with the reason that overrides its policy. */
public record RejectionModel(StateName from, TransitionName transition, ReasonConstant reason) { }
