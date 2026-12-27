package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.codegen.name.MemberName;

/** One accessor of a @StateGraphs interface. */
public record MachineAccessor(MemberName method, MachineModel machine) { }
