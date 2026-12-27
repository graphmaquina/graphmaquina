package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.MemberName;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** Looks up the members of a {@link TypeHeader} that a test asks about. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class HeaderMembers {

    /** The first member of {@code header} named {@code name}, which it must have. */
    static TypeHeader.Member named(TypeHeader header, MemberName name) {
        return header.members().stream()
                .filter((TypeHeader.Member candidate) -> candidate.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no member " + name + " on " + header.canonicalName()));
    }
}
