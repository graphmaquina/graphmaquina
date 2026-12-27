package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;

/** The names that several test classes give to an action or a guard, each written as the method it runs would be. */
public final class CallbackNames {

    public static final ActionName SUBMIT = new ActionName("submit");
    public static final ActionName PUBLISH = new ActionName("publish");
    public static final ActionName PUBLISH_PEER = new ActionName("publishPeer");
    public static final GuardName OPEN = new GuardName("open");
    public static final GuardName KYC_READY = new GuardName("kycReady");

    private CallbackNames() { }
}
