package io.github.graphmaquina.processor;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * What an edge of a fixture declares after its identifier, its states and its action, when it has one. Each text
 * starts with the comma that separates it from them.
 */
@Getter
@RequiredArgsConstructor
enum EdgeElements {

    NONE(""),

    PUBLISH_ACTION(", " + FacadeTexts.PUBLISH_ACTION),
    PUBLISH_ACTION_TWICE(", action = {" + FacadeTexts.PUBLISH_MARKER + ", " + FacadeTexts.PUBLISH_MARKER + "}"),

    EMPTY_HOOK(", afterCommit = {}"),
    NOTIFIED(FacadeTexts.NOTIFIED_HOOK),
    NOTIFIED_TWICE(", afterCommit = {DocActionsRefs.Notified.class, DocActionsRefs.Notified.class}"),

    /** The hook of {@code hooks.Doc}, a host the test adds to the sources. */
    HOOK_OF_ANOTHER_DOC(", afterCommit = hooks.DocRefs.Notified.class"),
    GUARD_AS_HOOK(", afterCommit = DocActionsRefs.Approved.class"),

    GUARD(", " + FacadeTexts.APPROVED_GUARD),
    GUARD_TWICE(", guards = {DocActionsRefs.Approved.class, DocActionsRefs.Approved.class}"),
    GUARD_AND_NOTIFIED(GUARD.elements + FacadeTexts.NOTIFIED_HOOK),

    /** Two guards of one member name, the second of a host the test adds to the sources. */
    GUARDS_OF_ONE_NAME(", guards = {DocActionsRefs.Approved.class, ReviewsRefs.Approved.class}"),
    ACTION_AS_GUARD(", guards = DocActionsRefs.Publish.class"),

    /** A guard of {@code Reviews}, a host the test adds to the sources. */
    GUARD_OF_REVIEWS(", guards = ReviewsRefs.Approved.class"),
    GUARD_READY(", guards = DocActionsRefs.Ready.class"),

    /** A guard of the host the test writes in the place of the one of the fixture. */
    GUARD_ELIGIBLE(", guards = DocActionsRefs.Eligible.class"),

    /** Another guard of a host the test writes in that place. */
    GUARD_OBSERVE(", guards = DocActionsRefs.Observe.class"),

    FAILURE_ROUTE(", onFailure = RETURN"),
    NOTIFIED_AND_FAILURE_ROUTE(NOTIFIED.elements + FAILURE_ROUTE.elements),
    TWO_FAILURE_ROUTES(", onFailure = {RETURN, SUBMIT}"),
    PUBLISH_AS_FAILURE_ROUTE(", onFailure = PUBLISH"),
    CONTINUING_WITHOUT_FAILURE_ROUTE(", onFailureContinues = true"),
    CONTINUING_FAILURE_ROUTE(FAILURE_ROUTE.elements + CONTINUING_WITHOUT_FAILURE_ROUTE.elements),
    CONTINUING_RECOVERY("""
            , recoveries = {
                @DocsGraph.Recovery(kind = Busy.class, transition = RETURN, continueChain = true)}"""),
    FAIL_AS_RECOVERY(", recoveries = @DocsGraph.Recovery(kind = Unavailable.class, transition = FAIL)"),

    /** The exit of a sub-machine as the failure route and as a recovery. */
    EXIT_AS_ROUTES("""
            , onFailure = COMPLETE,
                    recoveries = @DocsGraph.Recovery(kind = Lost.class, transition = COMPLETE)"""),

    FAILS_ON_IO(", failsOn = java.io.IOException.class"),
    FAILS_ON_UNCHECKED_IO(", failsOn = java.io.UncheckedIOException.class"),
    FAILS_ON_BROKEN(", failsOn = Broken.class"),
    FAILS_ON_EXCEPTION(", failsOn = Exception.class"),
    FAILS_ON_RUNTIME_EXCEPTION(", failsOn = RuntimeException.class"),

    /** A cancellation, a subtype of it the test adds to the sources, and the two wrappers the runtime opens. */
    FAILS_ON_WHAT_NEVER_MATCHES(", failsOn = {java.util.concurrent.CancellationException.class, Halted.class,"
            + " java.util.concurrent.CompletionException.class, java.util.concurrent.ExecutionException.class}"),

    /** A type of the JDK and a subtype of a wrapper, which the test adds to the sources. */
    FAILS_ON_A_SUBTYPE_OF_A_WRAPPER(", failsOn = {IllegalStateException.class, Wrapped.class}"),
    TWO_GUARDS_AND_FAILS_ON_IO(", guards = {DocActionsRefs.Ready.class, DocActionsRefs.Approved.class},"
            + " failsOn = IOException.class"),
    GUARD_TWICE_AND_FAILS_ON_RUNTIME_EXCEPTION(GUARD_TWICE.elements + FAILS_ON_RUNTIME_EXCEPTION.elements),

    ZERO_TIMEOUT(", timeout = @Timeout"),
    NANOSECOND_TIMEOUT(", timeout = @Timeout(nanos = 1)"),
    ONE_SECOND_TIMEOUT(", timeout = @Timeout(seconds = 1)"),
    TWO_SECOND_TIMEOUT(", timeout = @Timeout(seconds = 2)"),
    TWO_TIMEOUTS(", timeout = {@Timeout(seconds = 1), @Timeout(seconds = 2)}"),
    LONGEST_TIMEOUT(", timeout = @Timeout(seconds = Long.MAX_VALUE, nanos = 999999999)"),
    NEGATIVE_TIMEOUT(", timeout = @Timeout(seconds = -1)"),
    TIMEOUT_WITH_A_SECOND_OF_NANOS(", timeout = @Timeout(seconds = 1, nanos = 1000000000)"),
    TIMEOUT_WITH_NEGATIVE_NANOS(", timeout = @Timeout(seconds = 1, nanos = -1)"),

    /** The pair {@code Duration.ofSeconds} overflows on. */
    OVERFLOWING_TIMEOUT(", timeout = @Timeout(seconds = Long.MAX_VALUE, nanos = 1000000000)");

    private final String elements;
}
