package io.github.graphmaquina.fixtures;

/**
 * The texts that several test classes write alike: a value or a reason that a test gives and reads back, and messages
 * of the library. Each message is written out here, never read from the library, so a test that compares with it pins it.
 */
public final class SharedTexts {

    /** An entity, where any object is one. */
    public static final String ENTITY = "e";

    /** A value, where any object is one. */
    public static final String VALUE = "value";

    /** The reason a test gives for a failure. */
    public static final String DECLINED = "declined";

    /** The reason a test gives for a rejection, where any text is one. */
    public static final String NO = "no";

    /** What an exception of a service that has no reviewer says. */
    public static final String REVIEWER_UNAVAILABLE = "reviewer unavailable";

    /** What an exception says when a {@code toString()} throws it. */
    public static final String UNPRINTABLE = "unprintable";

    /** What an error says when a {@code toString()} throws it. */
    public static final String BROKEN_TO_STRING = "broken toString";

    /** How the library writes the edge that submits a draft. */
    public static final String SUBMIT_EDGE = "DRAFT -SUBMIT-> REVIEW";

    /** What the library says after the name of a class that is no failure kind. */
    public static final String NOT_A_FAILURE_KIND = " is not a failure kind; a failure kind is a named final class or"
            + " record that implements FailureKind and is not an interface, an enum, a local or anonymous class, or a"
            + " Throwable";

    /** The message of the library for a blank reason. */
    public static final String BLANK_REASON = "reason must not be blank";

    /** The message of a null transition. */
    public static final String NULL_TRANSITION = "transition is marked non-null but is null";

    private SharedTexts() { }
}
