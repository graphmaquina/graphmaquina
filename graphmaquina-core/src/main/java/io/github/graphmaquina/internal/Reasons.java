package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.RejectionDetail;
import io.github.graphmaquina.api.RejectionReason;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;

/** The reasons of refusals: how those that hold them check, keep and print them. Not part of the API. */
public final class Reasons {

    private Reasons() { }

    /**
     * An unmodifiable copy of {@code rejectionReasons} in its iteration order, which {@code Map.copyOf} would replace
     * by one that changes per JVM: the reasons are drawn in it.
     *
     * @throws NullPointerException if an identifier or a reason is null
     */
    public static <T, R> Map<T, R> orderedReasons(@NonNull Map<T, ? extends R> rejectionReasons) {
        Map<T, R> ordered = new LinkedHashMap<>();
        rejectionReasons.forEach((T transition, R reason) -> ordered.put(
                Objects.requireNonNull(transition, "rejected transition"),
                Objects.requireNonNull(reason, "rejection reason")));
        return Collections.unmodifiableMap(ordered);
    }

    /** Whether the text of {@code reason} is null or blank. What {@code text()} throws propagates. */
    public static boolean isBlank(@NonNull RejectionReason reason) {
        return isBlank(Optional.ofNullable(reason.text()));
    }

    private static boolean isBlank(Optional<String> text) {
        return text.map(String::isBlank).orElse(true);
    }

    /**
     * Refuses what a guard may not reject with: a detail that names no reason, a reason that is no enum constant, a
     * detail that names another reason, and a null or blank text, of the reason or of the detail that comes with it, in
     * this order. What {@code text()} throws propagates.
     *
     * @throws NullPointerException if the detail names no reason
     * @throws IllegalArgumentException for any other, saying which
     */
    public static void requireGiven(@NonNull RejectionReason reason, @NonNull Optional<RejectionDetail<?>> detail) {
        Optional<RejectionReason> named = detail.map((RejectionDetail<?> given) ->
                Objects.requireNonNull(given.reason(), "the reason of a detail"));
        if (reason instanceof EngineReason) {
            throw new IllegalArgumentException("the library worded this reason, and a guard rejects with an enum"
                    + " constant: give one of your own");
        }
        if (!(reason instanceof Enum<?>)) {
            throw new IllegalArgumentException("a guard rejects with an enum constant, not with a "
                    + reason.getClass().getName());
        }
        if (named.isPresent() && named.get() != reason) {
            throw new IllegalArgumentException("the detail of a rejection must name its reason");
        }
        if (isBlank(reason) || (detail.isPresent() && isBlank(Optional.ofNullable(detail.get().text())))) {
            throw new IllegalArgumentException(Messages.BLANK_REASON_MESSAGE);
        }
    }

    /**
     * The text of a refusal, that of its detail when it has one, printed as {@link Texts#showText} does. Whoever prints
     * a refusal asks this method: a reason in a concatenation prints its {@code toString()}, which may be another text.
     */
    public static String text(@NonNull RejectionReason reason, @NonNull Optional<RejectionDetail<?>> detail) {
        return detail.isPresent() ? Texts.showText(detail.get()::text) : Texts.showText(reason::text);
    }
}
