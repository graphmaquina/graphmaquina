package io.github.graphmaquina.test;

import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.test.internal.Checks;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/** Chainable, typed assertion over a {@link GuardResult}. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class GuardResultAssert {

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
        Checks.equal("guard result", "reason", reason, reject.reason());
        return this;
    }

    private <V extends GuardResult> V narrow(Class<V> variant) {
        return Checks.narrow("guard result", "kind", variant, actual);
    }
}
