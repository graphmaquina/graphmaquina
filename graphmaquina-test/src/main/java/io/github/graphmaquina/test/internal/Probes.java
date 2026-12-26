package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.name.CallbackName;
import io.github.graphmaquina.test.ViewContext;

/** How the failures of a probe name it. */
public final class Probes {

    private Probes() { }

    /** The probe declared under {@code name}. */
    public static ViewContext contextOf(CallbackName name) {
        return new ViewContext("probe " + name);
    }

    /** The calls the probe declared under {@code name} received. */
    public static ViewContext callsOf(CallbackName name) {
        return new ViewContext(contextOf(name) + " calls");
    }
}
