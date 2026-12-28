package io.github.graphmaquina.test;

import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.RejectionDetail;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/** Chainable, typed assertion over a {@link GuardResult}. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class GuardResultAssert {

    private static final ViewContext CONTEXT = RootView.GUARD_RESULT.context();

    private final GuardResult actual;

    public static GuardResultAssert assertThat(GuardResult actual) {
        return new GuardResultAssert(actual);
    }

    public GuardResultAssert isPass() {
        narrow(GuardResult.Pass.class);
        return this;
    }

    public GuardResultAssert isRejected() {
        narrow(GuardResult.Reject.class);
        return this;
    }

    /** The constant the guard gave, alone or in its detail. */
    public GuardResultAssert hasReason(@NonNull RejectionReason reason) {
        GuardResult.Reject reject = narrow(GuardResult.Reject.class);
        Checks.equal(CONTEXT, FixedProperty.REASON, reason, reject.reason());
        return this;
    }

    /** The detail the guard gave, compared by value; a rejection without one fails. */
    public GuardResultAssert hasDetail(@NonNull RejectionDetail<?> expected) {
        GuardResult.Reject reject = narrow(GuardResult.Reject.class);
        Checks.equal(CONTEXT, FixedProperty.DETAIL, Optional.of(expected), reject.detail());
        return this;
    }

    private <V extends GuardResult> V narrow(Class<V> variant) {
        return Checks.narrow(CONTEXT, FixedProperty.KIND, variant, actual);
    }
}
