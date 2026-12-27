package io.github.graphmaquina.test.internal;

import java.util.Locale;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import lombok.NonNull;

/** How the label of an enum constant follows from the constant's name, so that no enum of this module writes it again. */
public enum LabelStyle {

    /** Words in lower case: {@code aborted automatic step} for {@code ABORTED_AUTOMATIC_STEP}. */
    WORDS {
        @Override
        public String label(@NonNull Enum<?> constant) {
            return constant.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        }
    },

    /** The name of a Java member: {@code automaticChain} for {@code AUTOMATIC_CHAIN}. */
    LOWER_CAMEL {
        @Override
        public String label(@NonNull Enum<?> constant) {
            return WORD_START.matcher(constant.name().toLowerCase(Locale.ROOT))
                    .replaceAll((MatchResult start) -> start.group(1).toUpperCase(Locale.ROOT));
        }
    };

    private static final Pattern WORD_START = Pattern.compile("_(.)");

    /** The label of {@code constant} in this style. */
    public abstract String label(Enum<?> constant);
}
