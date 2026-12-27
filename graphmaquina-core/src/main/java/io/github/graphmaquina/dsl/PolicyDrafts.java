package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StatePolicy;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.internal.Reasons;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The policies and the rejections a graph declares, kept as written until {@code build()} resolves them. */
final class PolicyDrafts<S extends Enum<S>, T extends Enum<T>> {

    private final Class<S> states;
    private final Problems problems;
    private final Map<S, RejectionReason> otherwiseReasons;
    private final Map<S, Map<T, RejectionReason>> rejectionReasons;

    PolicyDrafts(Class<S> states, Problems problems) {
        this.states = states;
        this.problems = problems;
        this.otherwiseReasons = new EnumMap<>(states);
        this.rejectionReasons = new EnumMap<>(states);
    }

    /** The reason of a caller that gives a text in place of a constant. */
    static RejectionReason worded(String reason) {
        return EngineReason.of(reason);
    }

    /** Declares the policy of {@code state}; a second one is SG102. */
    void otherwise(S state, RejectionReason reason) {
        if (otherwiseReasons.putIfAbsent(state, reason) != null) {
            problems.add(DiagnosticCode.SG102,
                    state.ordinal(), -1, DiagnosticMessages.describeSecondPolicy(StateName.of(state)));
        }
    }

    /** Declares the reason {@code state} refuses {@code transition} for; a second one is SG102. */
    void reject(S state, T transition, RejectionReason reason) {
        Map<T, RejectionReason> forState =
                rejectionReasons.computeIfAbsent(state, (S ignored) -> new LinkedHashMap<>());
        if (forState.putIfAbsent(transition, reason) != null) {
            problems.add(DiagnosticCode.SG102, state.ordinal(), transition.ordinal(),
                    DiagnosticMessages.describeSecondRejection(StateName.of(state), TransitionName.of(transition)));
        }
    }

    /**
     * The policy of each state that declares one or that {@code terminals} holds; a terminal state that declares none
     * gets the library's reason. Asked once {@link #check} found nothing, since {@link StatePolicy} refuses a reason
     * without a text.
     */
    Map<S, StatePolicy<S, T>> resolve(Set<S> terminals) {
        Map<S, StatePolicy<S, T>> resolved = new EnumMap<>(states);
        for (S state : states.getEnumConstants()) {
            Optional<RejectionReason> otherwise = Optional.ofNullable(otherwiseReasons.get(state));
            if (otherwise.isEmpty() && terminals.contains(state)) {
                otherwise = Optional.of(EngineReason.terminal(StateName.of(state)));
            }
            if (otherwise.isPresent()) {
                resolved.put(state, new StatePolicy<>(state, otherwise.get(),
                        rejectionReasons.getOrDefault(state, Map.of())));
            }
        }
        return resolved;
    }

    /**
     * SG103 for each declared reason, of a policy or of a rejection, whose text is null or blank. What {@code text()}
     * throws propagates.
     */
    void check() {
        otherwiseReasons.forEach((S state, RejectionReason reason) -> {
            if (Reasons.isBlank(reason)) {
                problems.add(DiagnosticCode.SG103, state.ordinal(), -1,
                        DiagnosticMessages.describeBlankPolicy(List.of(StateName.of(state))));
            }
        });
        rejectionReasons.forEach((S state, Map<T, RejectionReason> reasons) ->
                reasons.forEach((T transition, RejectionReason reason) -> {
                    if (Reasons.isBlank(reason)) {
                        problems.add(DiagnosticCode.SG103, state.ordinal(), transition.ordinal(),
                                DiagnosticMessages.describeBlankRejection(StateName.of(state),
                                        TransitionName.of(transition)));
                    }
                }));
    }

    /** The outline of the policy of each state that declares one or that {@code terminals} holds, in state order. */
    List<PolicyOutline> outlines(Set<S> terminals) {
        List<PolicyOutline> outlines = new ArrayList<>();
        for (S state : states.getEnumConstants()) {
            if (otherwiseReasons.containsKey(state) || terminals.contains(state)) {
                Set<TransitionName> rejected = new LinkedHashSet<>();
                for (T transition : rejectionReasons.getOrDefault(state, Map.of()).keySet()) {
                    rejected.add(TransitionName.of(transition));
                }
                outlines.add(new PolicyOutline(StateName.of(state), rejected));
            }
        }
        return outlines;
    }
}
