package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.Optional;

/** One rule of a watch. {@code peerState} is the state ALL_IN/ANY_IN/NONE_IN asks for and empty for CONDITION. */
public record RuleModel(RuleKind kind, Optional<StateName> peerState, Optional<Binding> condition,
                        TransitionName transition) { }
