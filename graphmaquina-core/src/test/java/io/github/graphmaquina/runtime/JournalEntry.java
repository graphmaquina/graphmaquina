package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.ActionRecord;
import io.github.graphmaquina.api.ActionStatus;
import io.github.graphmaquina.name.ActionName;
import java.util.List;

/** Which action of a call ran, for which entity, and how it ended. */
record JournalEntry(ActionName action, Object entity, ActionStatus status) {

    /** The entry of each action of {@code journal}, in order. */
    static List<JournalEntry> of(List<ActionRecord> journal) {
        return journal.stream().map((ActionRecord record) ->
                new JournalEntry(record.action(), record.entity(), record.status())).toList();
    }
}
