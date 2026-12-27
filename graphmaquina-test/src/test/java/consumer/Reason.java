package consumer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The reasons the tests give for a refusal or a failure, and the messages of the exceptions they throw. The library
 * only carries them, so what a text says never matters, only that the one given is the one read back.
 */
@Getter
@RequiredArgsConstructor
enum Reason {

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

    /** Expected by the assertions that must find another reason. */
    READY("ready"),

    /** Expected by the assertions that must find another reason and are not about a guard. */
    OTHER("other");

    private final String text;
}
