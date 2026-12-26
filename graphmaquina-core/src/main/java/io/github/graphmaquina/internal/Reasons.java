package io.github.graphmaquina.internal;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.NonNull;

/** The reasons of a state's policy, as the policy, its outline and its view all hold them. Not part of the API. */
public final class Reasons {

    private Reasons() { }

    /**
     * An unmodifiable copy of {@code rejectionReasons} in its iteration order, which {@code Map.copyOf} would replace
     * by one that changes per JVM: the reasons are drawn in it.
     *
     * @throws NullPointerException if an identifier or a reason is null
     */
    public static <T> Map<T, String> orderedReasons(@NonNull Map<T, String> rejectionReasons) {
        Map<T, String> ordered = new LinkedHashMap<>();
        rejectionReasons.forEach((T transition, String reason) -> ordered.put(
                Objects.requireNonNull(transition, "rejected transition"),
                Objects.requireNonNull(reason, "rejection reason")));
        return Collections.unmodifiableMap(ordered);
    }

    /** Whether one of {@code reasons} is blank. */
    public static boolean anyBlank(@NonNull Collection<String> reasons) {
        for (String reason : reasons) {
            if (reason.isBlank()) {
                return true;
            }
        }
        return false;
    }
}
