package consumer;

import java.time.Duration;

/** The fixed phrases a failed assertion reports in place of a value, written out as a user reads them. */
final class Reported {

    static final String NONE = "none";
    static final String NO_CAUSE = "no cause";
    static final String AN_EXCEPTION = "an exception";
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

    /** Ends every mismatch of a golden, after the difference it reports. */
    static final String REGENERATE = "\nrun with -Dgraphmaquina.goldens.update=true"
            + " -Dgraphmaquina.goldens.root=<source root> to regenerate it";

    private Reported() { }

    /** What a wait that ran out of its {@code budget} had expected. */
    static String within(Duration budget) {
        return "within " + budget;
    }
}
