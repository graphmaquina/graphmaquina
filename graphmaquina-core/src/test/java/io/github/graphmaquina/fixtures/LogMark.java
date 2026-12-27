package io.github.graphmaquina.fixtures;

import java.util.logging.LogRecord;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * What tells the lines of one kind from the others that a {@link LibraryLog} captures. Each text is written out here,
 * never read from the library, so a test that looks for a kind of line pins how the library marks it.
 */
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum LogMark {
    /** Any line of a call; the call's id follows. */
    CALL("call="),
    /** Any line of an eligibility check; the check's id follows. */
    CHECK("check="),
    /** What a call or a check failed with; it follows, in the lines of several kinds. */
    ERROR("error="),
    START(" start "),
    GUARD(" guard "),
    /** The last line of a call that returns, or of a check that answers. */
    END(" end "),
    CALL_END(" end code="),
    /** The last line of a check that answers. */
    VERDICT(" end verdict="),
    /** The last line of a call or of a check that throws. */
    FAILED(" failed "),
    CALL_FAILED(" failed phase="),
    CHECK_FAILED(" failed error="),
    COMMIT_CHECK(" commit-check "),
    SETTER(" setter "),
    COMMITTED(" committed "),
    /** The start of a sub-machine that a call committed. */
    STARTED(" started "),
    FLOW_PUT(" flow-put "),
    POISON(" poison "),
    COLLECT_ROLLBACK(" collect-rollback "),
    WATCH(" watch "),
    /** The warning about an observer that threw. */
    OBSERVER_THREW("threw in");

    private final String text;

    public boolean isIn(String line) {
        return line.contains(text);
    }

    public boolean isIn(LogRecord line) {
        return isIn(line.getMessage());
    }
}
