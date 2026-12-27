package io.github.graphmaquina.runtime;

import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The part an entity plays in a test, which is also its id. */
@Getter
@RequiredArgsConstructor
enum Role {
    /** The entity of the call. */
    ROOT("root"),
    /** The entity that a cascade of the root moves, or that its watch looks at. */
    PEER("peer"),
    FIRST("first"),
    SECOND("second"),
    THIRD("third"),
    PARENT("parent"),
    CHILD("child"),
    /** The entity that watches others. */
    OWNER("owner"),
    /** An entity of another call. */
    OTHER("other"),
    /** The entity that reacts to a watched one. */
    OBSERVER("observer"),
    WATCHED("watched"),
    /** The entity whose cascade is refused. */
    REFUSED("refused"),
    /** An entity of a cascade that collects failures. */
    ELEMENT("element");

    private final String id;

    /** A new doc of this role in {@code status}. */
    Doc doc(DocStatus status) {
        return new Doc(id, status);
    }
}
