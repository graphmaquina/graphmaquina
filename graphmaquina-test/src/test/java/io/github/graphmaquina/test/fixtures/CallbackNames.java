package io.github.graphmaquina.test.fixtures;

import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;

/**
 * The names that more than one test, or a test and its fixture, give a callback. The type of each one says what it
 * names, so an action's name cannot stand where a guard's belongs. A name only one test file knows stays in that file.
 */
public final class CallbackNames {

    public static final ActionName PREPARE_ACTION = new ActionName("prepare");
    public static final ActionName FINISH_ACTION = new ActionName("finish");
    public static final ActionName PUBLISH_ACTION = new ActionName("publish");
    public static final ActionName ADVANCE_ACTION = new ActionName("advance");
    public static final ActionName CLOSE_ACTION = new ActionName("close");
    public static final ActionName FLIP_ACTION = new ActionName("flip");
    public static final ActionName SEND_SHIPMENT_ACTION = new ActionName("SendShipment");

    /** An action no test machine declares, for the assertions that must not find it. */
    public static final ActionName UNDECLARED_ACTION = new ActionName("undeclared");

    public static final GuardName FIRST_GUARD = new GuardName("first");
    public static final GuardName SECOND_GUARD = new GuardName("second");
    public static final GuardName GATE_GUARD = new GuardName("gate");
    public static final GuardName OPEN_GUARD = new GuardName("open");
    public static final GuardName FINISH_GUARD = new GuardName("canFinish");
    public static final GuardName PAID_GUARD = new GuardName("paid");
    public static final GuardName REMOTE_GUARD = new GuardName("remote");
    public static final GuardName QUOTA_GUARD = new GuardName("quota");

    public static final HookName AUDIT_HOOK = new HookName("audit");
    public static final HookName NOTIFY_HOOK = new HookName("notify");

    public static final ConditionName READY_CONDITION = new ConditionName("ready");
    public static final ConditionName STALLED_CONDITION = new ConditionName("stalled");

    private CallbackNames() { }
}
