package consumer;

import java.time.Duration;

/**
 * The fixed phrases of the library that several tests expect, written out as a user reads them: what a failed assertion
 * reports in place of a value, what refuses an argument or a snapshot, and the part of a longer message that never
 * changes.
 */
final class Reported {

    static final String NONE = "none";
    static final String NO_CAUSE = "no cause";
    static final String AN_EXCEPTION = "an exception";
    static final String COMPLETED = "completed";
    static final String COMPLETED_NORMALLY = "completed normally";
    static final String NORMAL_RESULT = "normal result";
    static final String WAIT_EXPIRED = "test wait expired";
    static final String THREAD_INTERRUPTED = "test thread interrupted";
    static final String OPEN_FIXTURE = "an open fixture";
    static final String CLOSED = "closed";
    static final String NO_INVOCATION = "no invocation arrived";
    static final String STAGE_TO_AWAIT = "a stage to await";
    static final String MATCHING_GOLDEN = "matching golden";
    static final String EXISTING_GOLDEN = "an existing golden resource";

    static final String BUDGET_NOT_POSITIVE = "the budget must be positive, not PT0S";
    static final String UNSUPPORTED_VERSION = "unsupported snapshot version";

    /** The class of the failure follows. */
    static final String RECOVERY_CONTINUES_FOR = "recovery continues for ";

    /** Follows the name of a golden; the difference and a {@code >} follow it. */
    static final String CONTENT_DIFFERS = ": content expected <" + MATCHING_GOLDEN + "> but was <";

    /** The system properties of the goldens, by the names a user types. */
    static final String UPDATE_PROPERTY = "graphmaquina.goldens.update";
    static final String ROOT_PROPERTY = "graphmaquina.goldens.root";

    /** Ends every mismatch of a golden, after the difference it reports. */
    static final String REGENERATE = "\nrun with -D" + UPDATE_PROPERTY + "=true -D" + ROOT_PROPERTY
            + "=<source root> to regenerate it";

    private Reported() { }

    /** What a wait that ran out of its {@code budget} had expected. */
    static String within(Duration budget) {
        return "within " + budget;
    }
}
