package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.codegen.name.MemberName;
import javax.lang.model.element.TypeElement;

/**
 * The constant {@code name} of {@code type}, the enum of the reasons a machine refuses for. Each policy and each
 * rejection carries the enum of its constant, and {@link MachineTypes}, which also describes a machine that another
 * one watches or binds, does not: such a machine may come from a JAR whose consumer has no class of that enum.
 */
public record ReasonConstant(TypeElement type, MemberName name) { }
