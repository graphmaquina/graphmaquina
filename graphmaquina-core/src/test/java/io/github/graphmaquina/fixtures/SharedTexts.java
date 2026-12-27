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

    /** The reason of what is closed: a guard or a state that admits nothing. */
    public static final String CLOSED = "closed";

    /** The reason of the policy of a state, where any text is one. */
    public static final String WHY = "why";

    /** The identity of the only entity of a test. */
    public static final String ONLY_ID = "one";

    /** What an exception says, where any text is one. */
    public static final String BOOM = "boom";

    /** What a text or a value would be whose reading throws before it answers. */
    public static final String UNREACHED = "never";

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

    /** The message of a null flow. */
    public static final String NULL_FLOW = "flow is marked non-null but is null";

    /** The message of a null failure kind or rejection kind. */
    public static final String NULL_KIND = "kind is marked non-null but is null";

    /** The message of a null list of expected failures. */
    public static final String NULL_FAILS_ON = "failsOn is marked non-null but is null";

    /** How the library writes the edge that JANUARY takes from MONDAY to TUESDAY. */
    public static final String JANUARY_EDGE = "MONDAY -JANUARY-> TUESDAY";

    private SharedTexts() { }
}
