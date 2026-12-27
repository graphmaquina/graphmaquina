package io.github.graphmaquina.test;

import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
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

    public GuardResultAssert hasReason(@NonNull String reason) {
        GuardResult.Reject reject = narrow(GuardResult.Reject.class);
        Checks.equal(CONTEXT, FixedProperty.REASON, reason, reject.reason().text());
        return this;
    }

    private <V extends GuardResult> V narrow(Class<V> variant) {
        return Checks.narrow(CONTEXT, FixedProperty.KIND, variant, actual);
    }
}
