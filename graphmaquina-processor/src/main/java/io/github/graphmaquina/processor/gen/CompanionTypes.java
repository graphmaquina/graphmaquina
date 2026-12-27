package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.annotation.internal.UnboundCollaborator;
import io.github.graphmaquina.api.ChoiceEligibility;
import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.WatchCondition;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.runtime.StateMachines;
import java.time.Duration;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The names of the types of the library and of the JDK that a companion writes, a machine's or a set's, beside the ones
 * {@link SharedTypeNames} declares for the generator too. Each is claimed through {@link Names} before it is written.
 */
final class CompanionTypes {

    static final TypeName ACTION_NAME = TypeName.of(ActionName.class);
    static final TypeName CHOICE_ELIGIBILITY = TypeName.of(ChoiceEligibility.class);
    static final TypeName CLASS = TypeName.of(Class.class);
    static final TypeName COMPLETABLE_FUTURE = TypeName.of(CompletableFuture.class);
    static final TypeName CONDITION_NAME = TypeName.of(ConditionName.class);
    static final TypeName DURATION = TypeName.of(Duration.class);
    static final TypeName ELIGIBILITY = TypeName.of(Eligibility.class);
    static final TypeName EXCEPTION = TypeName.of(Exception.class);
    static final TypeName EXECUTOR = TypeName.of(Executor.class);
    static final TypeName GRAPH_BUILDER = TypeName.of(GraphBuilder.class);
    static final TypeName GRAPH_DEFINITION = TypeName.of(GraphDefinition.class);
    static final TypeName GUARD_NAME = TypeName.of(GuardName.class);
    static final TypeName HOOK_NAME = TypeName.of(HookName.class);
    static final TypeName ILLEGAL_ARGUMENT = TypeName.of(IllegalArgumentException.class);
    static final TypeName ILLEGAL_STATE = TypeName.of(IllegalStateException.class);
    static final TypeName INSTANT_SOURCE = TypeName.of(InstantSource.class);
    static final TypeName LIST = TypeName.of(List.class);
    static final TypeName MACHINE_KEY = TypeName.of(MachineKey.class);
    static final TypeName MACHINE_OBSERVER = TypeName.of(MachineObserver.class);
    static final TypeName MACHINE_REGISTRY = TypeName.of(MachineRegistry.class);
    static final TypeName OBJECTS = TypeName.of(Objects.class);
    static final TypeName OPTIONAL = TypeName.of(Optional.class);
    static final TypeName OUTCOME = TypeName.of(Outcome.class);
    static final TypeName OVERRIDE = TypeName.of(Override.class);
    static final TypeName SET = TypeName.of(Set.class);
    static final TypeName STATE_GRAPH = TypeName.of(StateGraph.class);
    static final TypeName STATE_MACHINE = TypeName.of(StateMachine.class);
    static final TypeName STATE_MACHINES = TypeName.of(StateMachines.class);
    static final TypeName SUPPLIER = TypeName.of(Supplier.class);
    static final TypeName THROWABLE = TypeName.of(Throwable.class);
    static final TypeName UNBOUND_COLLABORATOR = TypeName.of(UnboundCollaborator.class);
    static final TypeName WATCH_CONDITION = TypeName.of(WatchCondition.class);

    private CompanionTypes() {
    }
}
