package io.github.graphmaquina.test.fixtures;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The ids by which the tests tell the entities of one machine apart, for the ids that several tests give. A test that
 * needs a single entity takes the one of {@link TestDomain#entity}.
 */
@Getter
@RequiredArgsConstructor
public enum EntityId {

    FIRST("first"),
    SECOND("second"),
    LATER("later"),
    ROOT("root"),
    CHILD("child"),
    ABSENT("absent"),

    /** Shared by two entities, so that only their references tell them apart. */
    SAME("same-id"),

    /** The entity of a machine that is not the one the assertion is about. */
    FOREIGN("other"),

    /** The same, where the test also builds a twin of it. */
    STRANGER("o"),

    /** The watching entity a peer leads to. */
    OWNER("owner"),

    /** The parcel or payment of a test, and a second one that starts elsewhere or belongs to somebody else. */
    PARCEL("p1"),
    OTHER_PARCEL("p2"),

    /** What travels with a parcel, or holds its payment. */
    SHIPMENT("s1"),
    ORDER("o1"),

    /** The entities of the machines that a single test class declares. */
    GATED_PARCEL("p"),
    PEER("p"),
    TICKET("t"),
    TWIN("t"),
    BOX("b1"),
    TAG("t1"),

    /** The entities of a batch, and the one whose write fails. */
    ELEMENT("a"),
    OTHER_ELEMENT("b"),
    FAILED_WRITE("f");

    private final String text;
}
