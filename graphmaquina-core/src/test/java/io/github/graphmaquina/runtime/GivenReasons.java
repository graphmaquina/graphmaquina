package io.github.graphmaquina.runtime;

/**
 * What the failures and refusals that the tests of this package cause on purpose say. Each text is only given: a test
 * that expects a message or a log line with one of them writes that whole line out.
 */
final class GivenReasons {

    static final String BOOM = "boom";
    static final String DOWN = "down";
    static final String DECLINED = "declined";
    static final String NOT_READY = "not ready";
    static final String ROUTE_IT = "route it";
    static final String REFUSAL = "refused";
    static final String NO_CONTENT = "no content";
    static final String NO_REVIEWER = "no reviewer";
    static final String NOTHING_TO_REVIEW = "nothing to review";
    static final String REVIEWER_UNAVAILABLE = "reviewer unavailable";
    static final String PERSISTENCE_UNAVAILABLE = "persistence unavailable";
    static final String LEDGER_DOWN = "the ledger is down";
    static final String METRICS_DOWN = "metrics down";
    static final String CARD_DECLINED = "the card was declined";
    static final String ADDRESS_UNVERIFIABLE = "address cannot be verified";
    static final String OTHER_CALL_FAILED = "the other call failed";
    static final String UPLOAD_FAILED = "upload failed";
    static final String DISK_FULL = "disk full";
    static final String CLOCK_STOPPED = "clock stopped";
    static final String INVARIANT_BROKEN = "invariant broken";
    static final String HANDLER_INVARIANT = "handler invariant";
    static final String UNREADABLE = "unreadable";
    static final String UNPRINTABLE = "unprintable";
    static final String MESSAGE_UNREADABLE = "the message cannot be read";

    private GivenReasons() { }
}
