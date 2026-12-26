package io.github.graphmaquina.export;

import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The views of the tests, written with plain text: each method makes the names and calls the constructor it is for. */
public final class NamedViews {

    private NamedViews() { }

    static GraphView graph(String name, String initial, Set<String> terminals, List<String> states,
            List<TransitionView> transitions, List<PolicyView> policies, List<WatchView> watches) {
        return new GraphView(new MachineName(name), new StateName(initial), new LinkedHashSet<>(states(terminals)),
                states(states), transitions, policies, watches);
    }

    static GraphView graph(String name, String initial, Set<String> terminals, List<String> states,
            List<TransitionView> transitions, List<PolicyView> policies, List<WatchView> watches,
            List<SubmachineView> submachines) {
        return new GraphView(new MachineName(name), new StateName(initial), new LinkedHashSet<>(states(terminals)),
                states(states), transitions, policies, watches, submachines);
    }

    /** The view of a manual edge that declares no recovery rule. */
    public static TransitionView edge(String from, String transition, String to, TransitionKind kind,
            Optional<ActionName> action, List<GuardName> guards, boolean async, Optional<String> failureTransition,
            Optional<String> watchText) {
        return new TransitionView(new StateName(from), new TransitionName(transition), new StateName(to), kind, action,
                guards, async, failureTransition.map(TransitionName::new), watchText);
    }

    static TransitionView edge(String from, String transition, String to, TransitionKind kind,
            Optional<ActionName> action, List<GuardName> guards, boolean async, Optional<String> failureTransition,
            Optional<String> watchText, List<RecoveryView> recoveries, boolean automatic,
            Optional<Integer> automaticPosition, boolean failureContinues) {
        return new TransitionView(new StateName(from), new TransitionName(transition), new StateName(to), kind, action,
                guards, async, failureTransition.map(TransitionName::new), watchText, recoveries, automatic,
                automaticPosition, failureContinues);
    }

    static RecoveryView recovery(Class<? extends FailureKind> kind, String transition,
            List<Class<? extends Throwable>> failsOn, boolean continues) {
        return new RecoveryView(kind, new TransitionName(transition), failsOn, continues);
    }

    static PolicyView policy(String state, String otherwiseReason, Map<String, String> rejectionReasons) {
        Map<TransitionName, String> reasons = new LinkedHashMap<>();
        rejectionReasons.forEach((String transition, String reason) ->
                reasons.put(new TransitionName(transition), reason));
        return new PolicyView(new StateName(state), otherwiseReason, reasons);
    }

    static WatchView watch(String state, Class<?> peerEntity, List<String> rules) {
        return new WatchView(new StateName(state), peerEntity, rules);
    }

    static SubmachineView submachine(String state, GraphView child, Map<String, String> exits) {
        return new SubmachineView(new StateName(state), child, exits(exits));
    }

    /** {@code exits} by names, in its order, each null kept as null. */
    static Map<StateName, TransitionName> exits(Map<String, String> exits) {
        Map<StateName, TransitionName> names = new LinkedHashMap<>();
        exits.forEach((String terminal, String exit) -> names.put(terminal == null ? null : new StateName(terminal),
                exit == null ? null : new TransitionName(exit)));
        return names;
    }

    public static List<StateName> states(Iterable<String> texts) {
        List<StateName> names = new ArrayList<>();
        texts.forEach((String text) -> names.add(new StateName(text)));
        return names;
    }
}
