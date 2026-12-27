package io.github.graphmaquina.test;

import io.github.graphmaquina.test.internal.Argument;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.InputTypes;
import io.github.graphmaquina.test.internal.RootView;
import io.github.graphmaquina.test.internal.Wording.Wanted;
import io.github.graphmaquina.test.probe.ActionCall;
import io.github.graphmaquina.test.probe.GuardCall;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/** Chainable expectations over the operation input recorded by a synchronous or asynchronous probe. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class CallInputAssert {
    private final ViewContext context;
    private final Optional<?> input;

    public static CallInputAssert assertThat(GuardCall<?, ?, ?> actual) {
        return new CallInputAssert(RootView.GUARD_CALL.context(), actual == null ? null : actual.input());
    }

    public static CallInputAssert assertThat(ActionCall<?, ?, ?> actual) {
        return new CallInputAssert(RootView.ACTION_CALL.context(), actual == null ? null : actual.input());
    }

    /** Expects no argument (including a null argument) to have reached this callback. */
    public CallInputAssert hasNoInput() {
        Optional<?> recorded = Checks.subject(context, FixedProperty.INPUT, Wanted.EMPTY, input);
        if (recorded.isPresent()) {
            Checks.fail(context, FixedProperty.INPUT, Wanted.EMPTY, recorded.get());
        }
        return this;
    }

    /** Expects a present input equal to {@code expected}, using {@link Objects#equals}. */
    public CallInputAssert hasInput(@NonNull Object expected) {
        Checks.equal(context, FixedProperty.INPUT, expected,
                Checks.subject(context, FixedProperty.INPUT, expected, input).orElse(null));
        return this;
    }

    /** Expects the exact argument instance, even when another object would compare equal. */
    public CallInputAssert hasInputSameAs(@NonNull Object expected) {
        Checks.same(context, FixedProperty.INPUT_IDENTITY, expected,
                Checks.subject(context, FixedProperty.INPUT_IDENTITY, expected, input).orElse(null));
        return this;
    }

    /**
     * Expects a present input assignable to {@code type}, then runs the typed assertions. Missing or
     * incompatible input raises {@link GraphAssertionError}; failures from {@code assertions} propagate
     * unchanged. Null arguments and primitive type tokens are programming errors, even on a null subject.
     */
    public <I> CallInputAssert inputSatisfies(Class<I> type, Consumer<? super I> assertions) {
        InputTypes.referenceType(type);
        Argument.ASSERTIONS.require(assertions);
        Object value = Checks.subject(context, FixedProperty.INPUT_TYPE, type, input).orElse(null);
        if (!type.isInstance(value)) {
            Checks.fail(context, FixedProperty.INPUT_TYPE, type, value == null ? null : value.getClass());
        }
        assertions.accept(type.cast(value));
        return this;
    }
}
