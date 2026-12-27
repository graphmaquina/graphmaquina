package io.github.graphmaquina.test;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over an {@link ActionOutcome}. The expectations about a failure, its reason and its
 * failure kind, first require the {@code Failed} variant: an {@code Ok} outcome, or no outcome at all, fails them on
 * the property {@code kind} before the failure itself is read.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class ActionOutcomeAssert {

    private static final ViewContext CONTEXT = RootView.ACTION_OUTCOME.context();

    private final ActionOutcome actual;

    public static ActionOutcomeAssert assertThat(ActionOutcome actual) {
        return new ActionOutcomeAssert(actual);
    }

    public ActionOutcomeAssert isOk() {
        narrow(ActionOutcome.Ok.class);
        return this;
    }

    public ActionOutcomeAssert isFailed() {
        narrow(ActionOutcome.Failed.class);
        return this;
    }

    public ActionOutcomeAssert hasReason(@NonNull String reason) {
        ActionOutcome.Failed failed = narrow(ActionOutcome.Failed.class);
        Checks.equal(CONTEXT, FixedProperty.REASON, reason, failed.reason());
        return this;
    }

    /**
     * The failure kind the failed outcome carries, compared by identity: no class satisfies it but that very one,
     * {@link FailureKind} itself included. A failure without a kind reports a null actual value.
     *
     * @param expected the failure kind the outcome must carry
     * @return this view
     */
    public ActionOutcomeAssert hasFailureKind(@NonNull Class<? extends FailureKind> expected) {
        ActionOutcome.Failed failed = narrow(ActionOutcome.Failed.class);
        Checks.same(CONTEXT, FixedProperty.FAILURE_KIND, expected, failed.failureKind().orElse(null));
        return this;
    }

    public ActionOutcomeAssert hasNoFailureKind() {
        ActionOutcome.Failed failed = narrow(ActionOutcome.Failed.class);
        Optional<Class<? extends FailureKind>> none = Optional.empty();
        Checks.equal(CONTEXT, FixedProperty.FAILURE_KIND, none, failed.failureKind());
        return this;
    }

    private <V extends ActionOutcome> V narrow(Class<V> variant) {
        return Checks.narrow(CONTEXT, FixedProperty.KIND, variant, actual);
    }
}
