package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * An include or an exclude, as the POM spells it. Any text is one: a pattern no source matches narrows the compilation
 * all the same, and a regular expression that does not compile fails when a path is matched against it, not before.
 *
 * @param value the pattern, such as {@code fx/drafts/**} or {@code %regex[fx/.*]}
 */
record SourcePattern(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
