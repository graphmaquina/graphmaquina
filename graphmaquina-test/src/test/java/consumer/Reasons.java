package consumer;

/**
 * The reasons the tests give for a refusal or a failure, and the messages of the exceptions they throw. The library
 * only carries them, so what a text says never matters, only that the one given is the one read back.
 */
final class Reasons {

    static final String BOOM = "boom";
    static final String DOWN = "down";
    static final String AUDIT_DOWN = "audit down";
    static final String NO_STOCK = "no stock";
    static final String NOT_READY = "not ready";
    static final String NOT_PAID = "not paid";
    static final String DECLINED = "declined";
    static final String CONTENT_REJECTED = "content rejected";
    static final String CHANGE_OF_MIND = "change of mind";
    static final String REFUSED = "no";

    /** Expected by the assertions that must find another reason. */
    static final String READY = "ready";

    /** Expected by the assertions that must find another reason and are not about a guard. */
    static final String OTHER = "other";

    /** The rejection policy of a state whose rejections no test reads. */
    static final String UNREAD_POLICY = "x";

    private Reasons() { }
}
