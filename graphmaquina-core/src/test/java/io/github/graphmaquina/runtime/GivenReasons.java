package io.github.graphmaquina.runtime;

/**
 * What the failures and refusals that the tests of this package cause on purpose say. Each text is only given: a test
 * that expects a message or a log line with one of them writes that whole line out.
 */
final class GivenReasons {

    static final String DOWN = "down";
    static final String NOT_READY = "not ready";
    static final String ROUTE_IT = "route it";
    static final String REFUSAL = "refused";
    static final String NO_CONTENT = "no content";
    static final String NO_REVIEWER = "no reviewer";
    static final String NOTHING_TO_REVIEW = "nothing to review";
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
    static final String MESSAGE_UNREADABLE = "the message cannot be read";
    static final String REVIEWER_AWAY = "the reviewer is away";
    static final String NO_REVIEWER_LIST = "no reviewer list";
    static final String OUT_OF_REVIEWERS = "out of reviewers";
    static final String ROW_LOCKED = "the row is locked";
    static final String BOOKING_ROW_LOCKED = "the booking row is locked";
    static final String NO_OWNER_INDEX = "no owner index";
    static final String LOOKUP_BROKEN = "broken lookup";
    static final String TIMEOUT = "timeout";
    static final String STOPPED = "stop";
    static final String NO_ID = "no id";
    static final String HASH_CODE_FAILED = "hashCode failed";
    static final String ADAPTER_BUG = "adapter bug";
    static final String ENTRY_REFUSED = "the ledger refused the entry";
    static final String AUDIT_DOWN = "the audit is down";
    static final String OBSERVER_FAILED = "observer failed";
    static final String OBSERVER_INVARIANT = "observer invariant";
    static final String WARNING_BACKEND_FAILED = "warning backend failed";
    static final String SHIP_FAILED = "ship failed";
    static final String COLLECTION_UNREADABLE = "the collection cannot be read";
    static final String SCHEDULER_DOWN = "the scheduler is down";
    static final String MESSAGE_READ_FAILED = "the message read failed";
    static final String STORE_UNREACHABLE = "store unreachable";
    static final String CLOCK_BROKEN = "broken clock";
    static final String IDENTITY_UNPRINTABLE = "the identity cannot be printed";
    static final String PEER_UNREADABLE = "the peer cannot be read";
    static final String CONDITION_BROKEN = "broken condition";
    static final String GUARD_FAILED = "the guard failed";
    static final String CHILD_ONLY_GOES = "a child only goes";
    static final String PARENT_ONLY_COMPLETES = "a parent only completes";
    static final String FLUSH_FAILED = "flush failed";
    static final String OUT_OF_STOCK = "out of stock";
    static final String RETRY_REFUSED = "retry refused";
    static final String ACTION_FAILED = "the action failed";
    static final String ELEMENT_FAILED = "the element failed";
    static final String VERIFIER_SILENT = "the verifier did not answer";

    private GivenReasons() { }
}
