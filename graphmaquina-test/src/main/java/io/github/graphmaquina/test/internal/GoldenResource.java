package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.test.ViewContext;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The name of the class-path resource that holds a golden: relative, with {@code /} as its only separator, so that
 * update mode can never be steered out of its source root. It refuses an empty name, one that starts with {@code /},
 * one with a backslash or a NUL, one with a drive prefix, and one with an empty segment, a {@code .} or a {@code ..}.
 * A caller that guards a null subject makes the name first, because a malformed one is an error of the calling test
 * either way.
 */
public record GoldenResource(String value) {

    /** What a segment of a name cannot be: empty, or a directory named relative to another. */
    static final Pattern RELATIVE_SEGMENT = Pattern.compile("\\.{0,2}");

    /** @throws IllegalArgumentException if the name is not a relative, slash-separated path */
    public GoldenResource {
        // By hand: @NonNull would name the component, and a test that passes no name reads about its resource.
        Objects.requireNonNull(value, "resource is marked non-null but is null");
        if (value.isEmpty()) {
            throw new IllegalArgumentException("the resource name is empty");
        }
        if (value.charAt(0) == '/') {
            throw new IllegalArgumentException(describe(value) + " must be relative");
        }
        if (value.indexOf('\\') >= 0 || value.indexOf((char) 0) >= 0) {
            throw new IllegalArgumentException(describe(value)
                    + " must use / as its only separator and carry no NUL");
        }
        if (value.length() >= 2 && Character.isLetter(value.charAt(0)) && value.charAt(1) == ':') {
            throw new IllegalArgumentException(describe(value) + " carries a drive prefix");
        }
        for (String segment : value.split("/", -1)) {
            if (RELATIVE_SEGMENT.matcher(segment).matches()) {
                throw new IllegalArgumentException(describe(value)
                        + " carries an empty or relative segment");
            }
        }
    }

    /** The golden as the failures of its comparison name it. */
    public ViewContext context() {
        return new ViewContext(value);
    }

    /** The name, as a refusal of it says it. */
    String describeName() {
        return describe(value);
    }

    /** The golden the name stands for, as a refusal of its text or of its file says it. */
    public String describeGolden() {
        return "the golden <" + value + ">";
    }

    /** A static one, because a name that is refused has no instance yet. */
    private static String describe(String spelling) {
        return "the resource <" + spelling + ">";
    }

    @Override
    public String toString() {
        return value;
    }
}
