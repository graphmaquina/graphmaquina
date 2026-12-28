package consumer;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The reasons the tests give for a refusal or a failure, and the messages of the exceptions they throw. The library
 * only carries them, so what a text says never matters, only that the one given is the one read back.
 */
@Getter
@RequiredArgsConstructor
enum Reason implements RejectionReason {

    BOOM("boom"),
    DOWN("down"),
    AUDIT_DOWN("audit down"),
    NO_STOCK("no stock"),
    NOT_READY("not ready"),
    NOT_PAID("not paid"),
    DECLINED("declined"),
    CONTENT_REJECTED("content rejected"),
    CHANGE_OF_MIND("change of mind"),
    REFUSED("no"),
    FORBIDDEN("forbidden"),
    NOT_YET("not yet"),
    NOT_HELD("not held"),
    CHILD_ENDS_IT("only the child ends it"),
    UNAVAILABLE("unavailable"),
    CANNOT_DECIDE("cannot decide"),
    PROVIDER_DOWN("provider down"),
    ENGINE_DOWN("engine down"),
    DEEP("deep"),
    DEEPEST("deepest"),
    NO_EDGE("no edge"),
    CHAIN_TOO_LONG("chain too long"),
    ENTITY_READ_THREW("reading the entity threw"),
    STATE_MOVED("the state moved"),
    NOTHING_WRITTEN("nothing written"),
    SETTER_THREW("a setter threw"),
    CONDITION_RAN("the condition ran"),
    MESSAGE_UNREADABLE("the message cannot be read"),
    NO_TITLE("no title"),
    CLOSED_FOR_THE_DAY("closed for the day"),
    STILL_CLOSED("still closed"),

    /** Said by the states of a test's own machine to an identifier they have no edge for. */
    ONLY_SENDING("only sending"),
    NEVER_ABANDONED("a new entity is never abandoned"),
    A_NEW_ONE_IS_PREPARED("a new entity is prepared"),
    A_READY_ONE_FINISHES("a ready entity finishes"),
    SENT_OR_LOST("a held parcel is either sent or lost"),
    PRINTS_OR_IS_VOIDED("a blank label either prints or is voided"),
    DRAFT_ONLY_REVIEWS("draft only reviews"),
    RETURNS_OR_ARCHIVES("review returns or archives"),
    SEALS_OR_IS_DISCARDED("an open box either seals or is discarded"),
    ONLY_STICKS("a loose tag only sticks"),

    /** Expected by the assertions that must find another reason. */
    READY("ready"),

    /** Expected by the assertions that must find another reason and are not about a guard. */
    OTHER("other");

    private final String text;
}
