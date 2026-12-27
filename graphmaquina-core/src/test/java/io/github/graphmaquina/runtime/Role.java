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
    ELEMENT("element"),
    /** An entity whose state is null. */
    UNSET("unset"),
    /** The last of several that one cascade moves. */
    LAST("last"),
    /** The entity that joins a collection once its cascade runs. */
    LATE("late"),
    /** The entity that a cascade of the child moves. */
    GRANDCHILD("grandchild"),
    /** The entity whose state cannot be read. */
    UNREADABLE("unreadable"),
    /** Entities of two machines that have one id. */
    SHARED("shared"),
    /** The entity whose step fails. */
    FAILING("failing"),
    /** The entity whose step would succeed, beside one that fails. */
    GOOD("good"),
    /** The entity that a watch function moves, which has no part in the watch. */
    BYSTANDER("bystander"),
    /** The entity whose move a watch hears of. */
    MOVED("moved"),
    /** A watched entity without an owner. */
    ORPHAN("orphan");

    private final String id;

    /** A new doc of this role in {@code status}. */
    Doc doc(DocStatus status) {
        return new Doc(id, status);
    }
}
