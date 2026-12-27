package io.github.graphmaquina.internal;

import lombok.NonNull;

/**
 * The texts that several classes of the library write in the messages of their exceptions, each declared once, so that
 * one refusal reads the same wherever it is made. Each constant is a constant expression, so a class that uses one does
 * not load this one. Not part of the API.
 */
public final class Messages {

    /** Refuses a blank name of a callback. */
    public static final String BLANK_NAME_MESSAGE = "name must not be blank";

    /** Refuses a blank reason. */
    public static final String BLANK_REASON_MESSAGE = "reason must not be blank";

    /** Ends the refusal of a null element, after the argument that holds it. */
    public static final String NULL_ELEMENT_SUFFIX = " contains a null element";

    /** Ends the refusal of a primitive class token, after what the token is the type of. */
    public static final String PRIMITIVE_TYPE_SUFFIX = " must be a reference type; use its wrapper class";

    /** Refuses an edge that continues a chain through a failure route it does not declare. */
    public static final String CONTINUATION_RULE = "onFailureContinues needs an onFailure";

    /** Refuses an edge that declares a timeout and no asynchronous action. */
    public static final String TIMEOUT_RULE = "timeout is only allowed on an asynchronous action";

    /** Starts the message of a call or a check that ended on a failure of no callback, before that failure. */
    public static final String ENGINE_STOPPED_PREFIX = "the engine could not go on: ";

    /** Starts the message of an abort whose entity could not be read, before what reading it threw. */
    public static final String UNREAD_ENTITY_PREFIX = "reading the entity threw ";

    /** Comes, in a refusal of a thread, between what was used and what its own thread is running. */
    public static final String WRONG_THREAD_TEXT = " can only be used from the thread running ";

    /** Names a context of a callback, before the machine it belongs to. */
    public static final String CONTEXT_PREFIX = "the context of ";

    /** Ends the refusal of a callback or an accessor that answered null, after what names it. */
    public static final String NULL_RESULT_SUFFIX = " returned null";

    /** Ends the refusal of an asynchronous callback that answered no stage at all, after what names it. */
    public static final String NULL_STAGE_SUFFIX = " returned a null stage";

    /** Ends the refusal of a machine that needs a timeout for its asynchronous edges, after why it needs one. */
    public static final String MISSING_TIMEOUT_SUFFIX = " and does not declare asyncTimeout(...)";

    /** Refuses a request for a machine that the registry lacks, before what names the request. */
    public static final String NO_MACHINE_PREFIX = "no machine is registered for ";

    /** Ends the refusal of a registry that lacks a machine, after what names that machine. */
    public static final String UNREGISTERED_SUFFIX = ", which is not in the registry";

    /** Ends the refusal of an input by a machine that takes none, after what names the machine. */
    public static final String NO_INPUT_SUFFIX = " does not support operation input";

    /** Stands for a state that was not read and for a destination that was never selected. */
    public static final String UNKNOWN_TEXT = "?";

    private Messages() { }

    /** Refuses a node that a graph does not hold, null among them. */
    public static String describeUnknownNode(Object node) {
        return "unknown node: " + node;
    }

    /** Refuses the null that the {@code ownerOf} of the watch of the state {@code stateText} names returned. */
    public static String describeNullOwner(@NonNull String stateText) {
        return "the ownerOf of " + stateText + NULL_RESULT_SUFFIX;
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
