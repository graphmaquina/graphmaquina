package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;

/**
 * What the tests share when they write a graph of docs: the names of its callbacks, one typed constant each, so that a
 * guard's name given for an action's does not compile.
 */
public final class DocParts {

    public static final ActionName SUBMIT_ACTION = new ActionName("Submit");
    public static final ActionName REVIEW_ACTION = new ActionName("Review");
    public static final ActionName COLLECT_ACTION = new ActionName("Collect");
    public static final ActionName PUBLISH_ACTION = new ActionName("Publish");
    public static final ActionName ARCHIVE_ACTION = new ActionName("Archive");
    public static final ActionName DISCARD_ACTION = new ActionName("Discard");
    public static final ActionName CASCADES_ACTION = new ActionName("cascades");
    public static final ActionName KEEPS_ACTION = new ActionName("keeps");
    public static final ActionName ASKS_ACTION = new ActionName("asks");
    public static final ActionName FETCH_ACTION = new ActionName("Fetch");
    public static final ActionName CLEANUP_ACTION = new ActionName("Cleanup");

    public static final GuardName READY_GUARD = new GuardName("Ready");
    public static final GuardName CAN_SUBMIT_GUARD = new GuardName("CanSubmit");
    public static final GuardName READS_GUARD = new GuardName("Reads");
    public static final GuardName CAN_PUBLISH_GUARD = new GuardName("CanPublish");
    public static final GuardName KEEP_GUARD = new GuardName("Keep");
    public static final GuardName PEEKS_GUARD = new GuardName("Peeks");
    public static final GuardName THROWS_GUARD = new GuardName("Throws");
    public static final GuardName REMOTE_GUARD = new GuardName("remote");
    public static final GuardName COUNTS_GUARD = new GuardName("counts");
    /** A guard that answers null. */
    public static final GuardName SILENT_GUARD = new GuardName("silent");
    /** Named as {@link #ASKS_ACTION}: each starts a check or a call of its own while it runs. */
    public static final GuardName ASKS_GUARD = new GuardName(ASKS_ACTION.value());
    public static final GuardName WAITS_GUARD = new GuardName("waits");

    /** The guards of an edge that has several, by the order they are declared in. */
    public static final GuardName A_GUARD = new GuardName("a");
    public static final GuardName B_GUARD = new GuardName("b");
    public static final GuardName C_GUARD = new GuardName("c");
    public static final GuardName D_GUARD = new GuardName("d");

    public static final HookName PERSIST_HOOK = new HookName("Persist");
    public static final HookName PUBLISHED_HOOK = new HookName("Published");
    public static final HookName NOTIFY_HOOK = new HookName("Notify");
    public static final HookName AUDIT_HOOK = new HookName("Audit");
    public static final HookName FIRST_HOOK = new HookName("First");
    public static final HookName SECOND_HOOK = new HookName("Second");

    public static final ConditionName ALWAYS = new ConditionName("always");
    public static final ConditionName RULE = new ConditionName("rule");
    public static final ConditionName BROKEN = new ConditionName("broken");
    public static final ConditionName BLOCKS = new ConditionName("blocks");

    private DocParts() { }
}
