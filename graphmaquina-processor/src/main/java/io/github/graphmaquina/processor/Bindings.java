package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CommitContext;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.processor.model.MachineTypes;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import lombok.RequiredArgsConstructor;

/**
 * What a method must look like to serve one role of a machine: which parameters the call passes it, which
 * result the engine understands, and how the pair is named when neither holds.
 *
 * <p>Nothing here searches for a method. The declaration to call is chosen by {@link SymbolResolver}, from the
 * exports the symbol names; these rules only say whether a chosen declaration suits the machine that uses
 * it.</p>
 */
@RequiredArgsConstructor
final class Bindings {

    /** What the method is used for; it fixes the expected signature. */
    enum Role { ACTION, GUARD, HOOK, CONDITION, LOOKUP }

    private final Signatures signatures;

    /**
     * Whether a method taking {@code parameters} and returning {@code returned} is usable as {@code role} of
     * {@code machine}. The types are the ones the method has where it is called, so a contract of a generic
     * base is judged with the host's own entity and states. An asynchronous result is a subtype of the completion
     * stage of the verdict, never a raw completion stage, which only an unchecked conversion would make one.
     */
    boolean fits(List<? extends TypeMirror> parameters, TypeMirror returned, Role role, MachineTypes machine,
                 Optional<MachineTypes> peer) {
        return switch (role) {
            case ACTION -> fitsVerdict(parameters, returned, machine, TransitionContext.class, ActionOutcome.class);
            case GUARD -> fitsVerdict(parameters, returned, machine, GuardContext.class, GuardResult.class);
            case HOOK -> fitsHook(parameters, returned, machine);
            case CONDITION -> peer.isPresent() && fitsCondition(parameters, returned, machine, peer.get());
            case LOOKUP -> peer.isPresent() && parameters.size() == 1
                    && signatures.same(parameters.get(0), peer.get().entity())
                    && signatures.same(returned, signatures.declared(Optional.class, machine.entity()));
        };
    }

    /**
     * Whether the method fits an action or a guard of {@code machine}: it takes the {@code context} of the machine
     * alone and returns {@code verdict}, or a completion stage of it.
     */
    private boolean fitsVerdict(List<? extends TypeMirror> parameters, TypeMirror returned, MachineTypes machine,
                                Class<?> context, Class<?> verdict) {
        return parameters.size() == 1
                && signatures.same(parameters.get(0), parameterized(context, machine))
                && (signatures.same(returned, signatures.declared(verdict))
                    || signatures.subtypeOf(returned,
                            signatures.declared(CompletionStage.class, signatures.declared(verdict))));
    }

    /** Whether the method fits a hook of {@code machine}: it takes the entity, then optionally the commit context. */
    private boolean fitsHook(List<? extends TypeMirror> parameters, TypeMirror returned, MachineTypes machine) {
        return (parameters.size() == 1 || (parameters.size() == 2
                && signatures.same(parameters.get(1),
                        signatures.declared(CommitContext.class, machine.states(), machine.transitions()))))
                && signatures.same(parameters.get(0), machine.entity()) && returned.getKind() == TypeKind.VOID;
    }

    /**
     * Whether the method fits a condition of {@code machine} over {@code peer}: it takes the entity, the peers and the
     * view of the peer machine, and returns a {@code boolean}.
     */
    private boolean fitsCondition(List<? extends TypeMirror> parameters, TypeMirror returned, MachineTypes machine,
                                  MachineTypes peer) {
        return parameters.size() == 3
                && signatures.same(parameters.get(0), machine.entity())
                && signatures.assignable(
                        signatures.declared(Collection.class, signatures.extendsWildcard(peer.entity())),
                        parameters.get(1))
                && signatures.same(parameters.get(2), parameterized(PeerView.class, peer))
                && returned.getKind() == TypeKind.BOOLEAN;
    }

    /** {@code type<E, S, T>} over the entity, the states and the transitions of {@code machine}. */
    private DeclaredType parameterized(Class<?> type, MachineTypes machine) {
        return signatures.declared(type, machine.entity(), machine.states(), machine.transitions());
    }

    /**
     * The static types of the arguments the generated code passes to a {@code role} of {@code machine}: the
     * parameters of the functional interface the DSL takes for that role, which the emitter compares the selected
     * method's parameters against. For a hook, {@code arity} is the selected method's parameter count and picks the
     * entity-only or the entity-plus-context form. A condition or a lookup without a peer gets none.
     */
    List<TypeMirror> arguments(Role role, MachineTypes machine, Optional<MachineTypes> peer, int arity) {
        return switch (role) {
            case ACTION -> List.of(parameterized(TransitionContext.class, machine));
            case GUARD -> List.of(parameterized(GuardContext.class, machine));
            case HOOK -> arity == 1 ? List.of(machine.entity())
                    : List.of(machine.entity(),
                            signatures.declared(CommitContext.class, machine.states(), machine.transitions()));
            case CONDITION -> peer.<List<TypeMirror>>map((MachineTypes found) -> List.of(
                    machine.entity(),
                    signatures.declared(Collection.class, signatures.extendsWildcard(found.entity())),
                    parameterized(PeerView.class, found))).orElseGet(List::of);
            case LOOKUP -> peer.<List<TypeMirror>>map((MachineTypes found) -> List.of(found.entity()))
                    .orElseGet(List::of);
        };
    }

    /** Whether the call is asynchronous, which only an action or a guard can be. */
    boolean isAsync(TypeMirror returned, Role role) {
        if (role != Role.ACTION && role != Role.GUARD) {
            return false;
        }
        return signatures.erasureIs(returned, CompletionStage.class)
                || signatures.subtype(returned, CompletionStage.class);
    }

    /** The exported category a role is served by; one symbol may export several of them. */
    static SymbolKind kind(Role role) {
        return switch (role) {
            case ACTION -> SymbolKind.ACTION;
            case GUARD -> SymbolKind.GUARD;
            case HOOK -> SymbolKind.HOOK;
            case CONDITION -> SymbolKind.CONDITION;
            case LOOKUP -> SymbolKind.LOOKUP;
        };
    }

    /** The declarations of a method {@code name} that would suit {@code role}, as a diagnostic offers them. */
    static String describeExpected(MemberName name, Role role, MachineTypes machine, Optional<MachineTypes> peer) {
        SimpleName e = machine.entityName();
        SimpleName s = machine.statesName();
        SimpleName t = machine.transitionsName();
        SimpleName p = peer.map(MachineTypes::entityName).orElse(new SimpleName("P"));
        SimpleName q = peer.map(MachineTypes::statesName).orElse(new SimpleName("Q"));
        SimpleName u = peer.map(MachineTypes::transitionsName).orElse(new SimpleName("U"));
        return switch (role) {
            case ACTION -> describeVerdict(ActionOutcome.class, TransitionContext.class, name, machine);
            case GUARD -> describeVerdict(GuardResult.class, GuardContext.class, name, machine);
            case HOOK -> "void " + name + "(" + e + ") or void " + name + "(" + e + ", CommitContext<" + s + ", " + t
                    + ">)";
            case CONDITION -> "boolean " + name + "(" + e + ", Collection<? extends " + p + ">, PeerView<"
                    + p + ", " + q + ", " + u + ">)";
            case LOOKUP -> describeOptional(machine) + " " + name + "(" + p + ")";
        };
    }

    /** The two declarations that take {@code context} and answer {@code verdict}, now or once a stage completes. */
    private static String describeVerdict(Class<?> verdict, Class<?> context, MemberName name, MachineTypes machine) {
        String signature = name + "(" + context.getSimpleName() + Refusals.describeTypeArguments(machine) + ")";
        return verdict.getSimpleName() + " " + signature + " or CompletionStage<" + verdict.getSimpleName() + "> "
                + signature;
    }

    /** The {@code Optional} of the entity of {@code machine}, as a diagnostic asks for it. */
    static String describeOptional(MachineTypes machine) {
        return "Optional<" + machine.entityName() + ">";
    }
}
