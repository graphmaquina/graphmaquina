package io.github.graphmaquina.fixtures;

/**
 * The texts that three or more test classes write alike: a reason that a test gives and reads back, and messages of
 * the library. Each message is written out here, never read from the library, so a test that compares with it pins it.
 */
public final class SharedTexts {

    /** The reason a test gives for a failure. */
    public static final String DECLINED = "declined";

    /** The message of the library for a blank reason. */
    public static final String BLANK_REASON = "reason must not be blank";

    /** The message of a null transition. */
    public static final String NULL_TRANSITION = "transition is marked non-null but is null";

    private SharedTexts() { }
}
