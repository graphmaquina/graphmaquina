package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.ActionRecord;
import io.github.graphmaquina.api.ActionStatus;
import io.github.graphmaquina.name.ActionName;
import java.util.List;

/** Which action of a call ran, and how it ended, without the entity it ran for. */
record ActionEnd(ActionName action, ActionStatus status) {

    static ActionEnd ok(ActionName action) { return new ActionEnd(action, ActionStatus.OK); }

    static ActionEnd failed(ActionName action) { return new ActionEnd(action, ActionStatus.FAILED); }

    static ActionEnd threw(ActionName action) { return new ActionEnd(action, ActionStatus.THREW); }

    /** The end of each action of {@code journal}, in order. */
    static List<ActionEnd> of(List<ActionRecord> journal) {
        return journal.stream().map((ActionRecord record) -> new ActionEnd(record.action(), record.status())).toList();
    }

    /** {@code name STATUS}, as a scenario prints it. */
    @Override
    public String toString() { return action + " " + status; }
}
