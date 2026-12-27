package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;

/**
 * The names that several test classes give to a callback, each written as the method it runs would be, and four of a
 * single letter for the tests in which any name does.
 */
public final class CallbackNames {

    public static final ActionName SUBMIT = new ActionName("submit");
    public static final ActionName PUBLISH = new ActionName("publish");
    public static final ActionName PUBLISH_PEER = new ActionName("publishPeer");
    public static final ActionName GO = new ActionName("go");
    public static final ActionName START = new ActionName("start");
    public static final ActionName FINISH = new ActionName("finish");
    public static final ActionName TOUCH = new ActionName("touch");
    public static final ActionName RECOVER = new ActionName("recover");
    /** An action that returns a failure. */
    public static final ActionName REFUSE = new ActionName("refuse");
    /** An asynchronous action. */
    public static final ActionName SLOW = new ActionName("slow");

    public static final GuardName OPEN = new GuardName("open");
    public static final GuardName KYC_READY = new GuardName("kycReady");
    public static final GuardName GATE = new GuardName("gate");
    public static final GuardName REVIEWED = new GuardName("reviewed");
    /** A guard that asks for the check of another entity. */
    public static final GuardName CHECKS = new GuardName("checks");

    public static final HookName SUBMITTED = new HookName("submitted");
    public static final HookName ON_REVIEW = new HookName("onReview");

    /** The condition of a rule that never matches. */
    public static final ConditionName NEVER_HOLDS = new ConditionName("never");

    /** The names of a test in which any one does. */
    public static final ActionName ACTION = new ActionName("A");
    public static final ActionName OTHER_ACTION = new ActionName("B");
    public static final GuardName GUARD = new GuardName("G");
    public static final HookName HOOK = new HookName("H");

    private CallbackNames() { }
}
