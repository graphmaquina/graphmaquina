package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.error.StateMachineException;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.TransitionName;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import lombok.NonNull;

/**
 * Rules on failure kinds and on throwable types: which classes are valid failure kinds, which throwable types are
 * forbidden as declared expected failures, and which throwables are never domain failures. Not part of the API.
 */
public final class FailureTypes {

    /** Which throwable types may be declared as expected failures, and why the others may not. */
    public static final String FORBIDDEN_THROWABLE_RULE = "only throwable types foreign to the library, and never"
            + " Throwable, Exception, RuntimeException, an Error or a CancellationException, which are never domain"
            + " failures, nor CompletionException or ExecutionException, which are unwrapped before matching:"
            + " declare the type of their cause";

    private FailureTypes() { }

    /** The throwable types that may not be declared as expected failures while their own subclasses may. */
    public static List<Class<? extends Throwable>> forbiddenThemselves() {
        return List.of(Throwable.class, Exception.class, RuntimeException.class, CompletionException.class,
                ExecutionException.class);
    }

    /** The throwable types that may not be declared as expected failures, and neither may their subclasses. */
    public static List<Class<? extends Throwable>> forbiddenWithSubclasses() {
        return List.of(Error.class, StateMachineException.class, CancellationException.class);
    }

    /** SG302: {@code failsOn} lists the type {@code typeText} names, which is forbidden. */
    public static String describeForbiddenFailsOn(@NonNull String typeText) {
        return "failsOn does not allow " + typeText + "; " + FORBIDDEN_THROWABLE_RULE;
    }

    /** SG302: the guard propagates the type {@code typeText} names, which is forbidden. */
    public static String describeForbiddenPropagation(@NonNull GuardName guard, @NonNull String typeText) {
        return Subject.of(guard) + " propagates " + typeText + ", which it may not; " + FORBIDDEN_THROWABLE_RULE;
    }

    /** SG302: the recovery rule lists the type {@code throwable} names, which is forbidden. */
    public static String describeForbiddenRecovery(@NonNull FailureKindName kind, @NonNull TransitionName transition,
                                                   @NonNull ThrowableName throwable) {
        return describeRecovery(kind, transition) + " does not allow " + throwable + "; "
                + FORBIDDEN_THROWABLE_RULE;
    }

    /** {@code recover(<kind>, <ID>)}, which names a recovery rule as the DSL declares it. */
    public static String describeRecovery(@NonNull FailureKindName kind, @NonNull TransitionName transition) {
        return "recover(" + kind + ", " + transition + ")";
    }

    /** SG303: the type {@code kind} names is not a failure kind. */
    public static String describeInvalidKind(@NonNull FailureKindName kind) {
        return kind + " is not a failure kind; a failure kind is a named final class or record that implements"
                + " FailureKind and is not an interface, an enum, a local or anonymous class, or a Throwable";
    }

    /** SG304: two recovery rules of one edge declare the failure kind {@code kind} names. */
    public static String describeRepeatedKind(@NonNull FailureKindName kind) {
        return "failure kind " + kind + " is declared by more than one recover";
    }

    /** SG304: one edge declares the throwable type {@code throwable} names twice as an expected failure. */
    public static String describeRepeatedThrowable(@NonNull ThrowableName throwable) {
        return throwable + " is declared more than once across recover and failsOn; a throwable type selects a single"
                + " route";
    }

    /**
     * Whether {@code type} is a valid failure kind: a named class, top-level or member, that is final and implements
     * {@link FailureKind}, and that is not an interface, an enum, a local, anonymous or hidden class, or a Throwable.
     * A final class is never abstract, so a valid kind is concrete; the class of a lambda that also implements the
     * marker is hidden, so it is not named.
     *
     * @param type the class to check
     * @return whether {@code type} is a valid failure kind
     */
    public static boolean isValidKind(Class<?> type) {
        // isFinal alone already refuses an interface, and an anonymous class as javac compiles it: the explicit
        // checks keep the predicate equal to the rule as written.
        return FailureKind.class.isAssignableFrom(type) && !type.isInterface() && !type.isEnum()
                && !type.isLocalClass() && !type.isAnonymousClass() && !type.isHidden()
                && Modifier.isFinal(type.getModifiers()) && !Throwable.class.isAssignableFrom(type);
    }

    /**
     * The message that refuses {@code type} as a failure kind, naming it by its binary name.
     *
     * @param type the class refused
     * @return the message
     */
    public static String invalidKindMessage(Class<?> type) {
        return describeInvalidKind(new FailureKindName(type.getName()));
    }

    /**
     * Returns {@code kind} when it is a valid failure kind, as {@link #isValidKind(Class)} defines it.
     *
     * @param kind the class to check
     * @return {@code kind}
     * @throws NullPointerException if {@code kind} is null
     * @throws IllegalArgumentException with {@link #invalidKindMessage(Class)} if {@code kind} is not a valid failure
     *     kind, which includes a raw {@code Class} of a class that does not implement {@link FailureKind}
     */
    public static Class<? extends FailureKind> requireValidKind(@NonNull Class<? extends FailureKind> kind) {
        if (!isValidKind(kind)) {
            throw new IllegalArgumentException(invalidKindMessage(kind));
        }
        return kind;
    }

    /**
     * Whether {@code type} is forbidden as a declared expected failure: Throwable, Exception and RuntimeException
     * themselves; an Error, a StateMachineException or a CancellationException, with their subtypes; exactly
     * CompletionException or ExecutionException, whose subclasses stay allowed; and any class that is not a
     * Throwable, which only a raw {@code Class} can carry. The throwable types in this list are the ones diagnostic
     * SG302 refuses.
     *
     * @param type the class to check
     * @return whether {@code type} is forbidden
     */
    public static boolean isForbiddenThrowable(Class<?> type) {
        if (!Throwable.class.isAssignableFrom(type) || forbiddenThemselves().contains(type)) {
            return true;
        }
        for (Class<? extends Throwable> forbidden : forbiddenWithSubclasses()) {
            if (forbidden.isAssignableFrom(type)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code cause} is never a domain failure, whatever an edge declares: an Error, a CancellationException or
     * a StateMachineException, with their subtypes.
     *
     * @param cause the throwable to check
     * @return whether {@code cause} is excluded
     */
    public static boolean isExcluded(Throwable cause) {
        return cause instanceof Error || cause instanceof CancellationException
                || cause instanceof StateMachineException;
    }
}
