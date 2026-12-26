package io.github.graphmaquina.processor;

import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;

/** What the diagnostics of a policy or a rejection say, from the names as its annotation spells them. */
final class PolicyMessages {

    private PolicyMessages() { }

    static String describeSecondPolicy(String stateSpelling) {
        return DiagnosticMessages.describeSecondPolicy(new StateName(stateSpelling));
    }

    static String describeBlankPolicy(List<String> stateSpellings) {
        return DiagnosticMessages.describeBlankPolicy(stateSpellings.stream().map(StateName::new).toList());
    }

    static String describeSecondRejection(String stateSpelling, String transitionSpelling) {
        return DiagnosticMessages.describeSecondRejection(new StateName(stateSpelling),
                new TransitionName(transitionSpelling));
    }

    static String describeBlankRejection(String stateSpelling, String transitionSpelling) {
        return DiagnosticMessages.describeBlankRejection(new StateName(stateSpelling),
                new TransitionName(transitionSpelling));
    }
}
