package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.CallRequest;
import io.github.graphmaquina.api.MachineKey;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * How the library prints what the application words, in a log line or in the message of an exception it builds: the
 * {@code toString()} of a value such as a failure, a flow value or an identity, and the {@code text()} of a refusal.
 * Printing it fails only for an Error that the application throws. Not part of the API.
 */
public final class Texts {

    private Texts() { }

    /** The method of the application whose answer is printed, as the marker that stands for a bad answer names it. */
    @RequiredArgsConstructor
    public enum Printed {
        TO_STRING("toString"), TEXT("text");

        private final String label;

        private String describeNull() {
            return "<" + label + " returned null>";
        }

        private String describeThrown(Throwable thrown) {
            return "<" + label + " threw " + thrown.getClass().getName() + ">";
        }
    }

    /**
     * What {@code request} asks of a machine, in the word a call and its log print: {@code execute},
     * {@code reevaluate}, {@code advance} or {@code choose}.
     */
    public static String describe(@NonNull CallRequest request) {
        return describeWords(request);
    }

    /** The name of {@code constant} in lower case, its words separated by spaces: {@code input type} for INPUT_TYPE. */
    public static String describeWords(@NonNull Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /**
     * {@code value.toString()}: {@code <toString returned null>} when that answers null, and
     * {@code <toString threw <class name>>} when it throws anything but an Error, a checked exception included, which
     * interrupts the thread again when it is an InterruptedException. An Error propagates.
     *
     * @param value the value to print
     * @return the text of {@code value}, never null
     * @throws NullPointerException if {@code value} is null
     */
    public static String show(@NonNull Object value) {
        return print(value).orElseGet(Printed.TO_STRING::describeNull);
    }

    /**
     * What {@code text}, the {@code text()} of a reason or of a detail, answers, a blank text as it is:
     * {@code <text returned null>} for null, and {@code <text threw <class name>>} when it throws anything but an
     * Error, which propagates.
     */
    public static String showText(@NonNull Supplier<String> text) {
        return print(text, Printed.TEXT).orElseGet(Printed.TEXT::describeNull);
    }

    /** {@code value.toString()}, or the text of what it threw, as {@link #show} says; empty when it answers null. */
    private static Optional<String> print(Object value) {
        return print(value::toString, Printed.TO_STRING);
    }

    private static Optional<String> print(Supplier<String> text, Printed method) {
        try {
            return Optional.ofNullable(text.get());
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable unprintable) {
            Interrupts.keep(unprintable);
            return Optional.of(method.describeThrown(unprintable));
        }
    }

    /** {@code <toString threw <class name>>}, which stands for a value whose {@code toString()} threw {@code thrown}. */
    public static String describeUnprintable(@NonNull Throwable thrown) {
        return Printed.TO_STRING.describeThrown(thrown);
    }

    /** {@code key#id}, which names an entity by its machine and its identity, printed as {@link #showIdentity} does. */
    public static String showEntity(@NonNull MachineKey<?, ?, ?> key, @NonNull Object id) {
        return joinEntity(key, showIdentity(id));
    }

    /** {@code key#identityText}, for an identity that is printed already. */
    public static String joinEntity(@NonNull MachineKey<?, ?, ?> key, @NonNull String identityText) {
        return key + "#" + identityText;
    }

    /**
     * The text of an identity, printed after its machine key and {@code #}: {@code id.toString()}, {@code null} when
     * that answers null, and {@code <toString threw <class name>>} when it throws anything but an Error, a checked
     * exception included, which interrupts the thread again when it is an InterruptedException. An Error propagates.
     *
     * @param id the identity to print
     * @return the text of {@code id}, never null
     * @throws NullPointerException if {@code id} is null
     */
    public static String showIdentity(@NonNull Object id) {
        return print(id).orElse("null");
    }
}
