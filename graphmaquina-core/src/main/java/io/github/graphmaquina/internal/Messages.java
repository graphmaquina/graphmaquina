package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.MachineKey;
import lombok.NonNull;

/**
 * The texts that several classes of the library write in the messages of their exceptions, each declared once, so that
 * one refusal reads the same wherever it is made. A text that names something is a method that takes it, called only
 * once there is something to refuse. A constant is a sentence that names nothing, or one that another module ends its
 * own with; each is a constant expression, so a class that uses one does not load this one. Not part of the API.
 */
public final class Messages {

    /** Refuses a blank name of a callback. */
    public static final String BLANK_NAME_MESSAGE = "name must not be blank";

    /** Refuses a blank reason. */
    public static final String BLANK_REASON_MESSAGE = "reason must not be blank";

    /** Ends the refusal of a primitive class token, after what the token is the type of. */
    public static final String PRIMITIVE_TYPE_SUFFIX = " must be a reference type; use its wrapper class";

    /** Refuses an edge that continues a chain through a failure route it does not declare. */
    public static final String CONTINUATION_RULE = "onFailureContinues needs an onFailure";

    /** Refuses an edge that declares a timeout and no asynchronous action. */
    public static final String TIMEOUT_RULE = "timeout is only allowed on an asynchronous action";

    private Messages() { }

    /** Refuses a request for a machine by {@code key}, which the registry lacks. */
    public static String describeNoMachine(@NonNull MachineKey<?, ?, ?> key) {
        return describeNoMachine(key.toString());
    }

    /** Refuses a request for a machine by {@code facade}, which no machine of the registry declares. */
    public static String describeNoMachine(@NonNull Class<?> facade) {
        return describeNoMachine("the facade " + facade.getName());
    }

    private static String describeNoMachine(String requestText) {
        return "no machine is registered for " + requestText;
    }

    /** Names {@code key} and says that the registry lacks it, to end the refusal of a graph that points to it. */
    public static String describeUnregistered(@NonNull MachineKey<?, ?, ?> key) {
        return key + ", which is not in the registry";
    }

    /** Refuses a node that a graph does not hold, null among them. */
    public static String describeUnknownNode(Object node) {
        return "unknown node: " + node;
    }

    /** Refuses the null that the {@code ownerOf} of the watch of the state {@code stateText} names returned. */
    public static String describeNullOwner(@NonNull String stateText) {
        return Subject.of(StateMember.OWNER_OF, stateText).describeNull();
    }

    /** Says that a call or a check ended on {@code error}, a failure of no callback. */
    public static String describeStopped(@NonNull Throwable error) {
        return "the engine could not go on: " + Texts.show(error);
    }

    /** Refuses {@code state}, which is no constant of {@code states}, by its {@code name()}. */
    public static String describeForeignState(@NonNull Class<?> states, @NonNull Enum<?> state) {
        return "state must belong to " + states.getName() + ": " + state.name();
    }

    /** Refuses {@code transition}, which is no constant of {@code transitions}, by its {@code name()}. */
    public static String describeForeignTransition(@NonNull Class<?> transitions, @NonNull Enum<?> transition) {
        return "transition must belong to " + transitions.getName() + ": " + transition.name();
    }
}
