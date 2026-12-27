package io.github.graphmaquina.test.fixtures;

import lombok.NonNull;

/**
 * The id by which the tests tell the entities of one machine apart. The constants are the ids that several tests give;
 * an id only one test knows is created there. A test that needs a single entity takes the one of
 * {@link TestDomain#entity}.
 */
public record EntityId(@NonNull String text) {

    public static final EntityId FIRST = new EntityId("first");
    public static final EntityId SECOND = new EntityId("second");
    public static final EntityId LATER = new EntityId("later");
    public static final EntityId ROOT = new EntityId("root");
    public static final EntityId CHILD = new EntityId("child");
    public static final EntityId ABSENT = new EntityId("absent");

    /** Shared by two entities, so that only their references tell them apart. */
    public static final EntityId SAME = new EntityId("same-id");

    /** The entity of a machine that is not the one the assertion is about. */
    public static final EntityId FOREIGN = new EntityId("other");

    /** The same, where the test also builds a twin of it. */
    public static final EntityId STRANGER = new EntityId("o");

    /** The watching entity a peer leads to. */
    public static final EntityId OWNER = new EntityId("owner");

    /** The parcel or payment of a test, and others that start elsewhere or belong to somebody else. */
    public static final EntityId PARCEL = new EntityId("p1");
    public static final EntityId OTHER_PARCEL = new EntityId("p2");
    public static final EntityId THIRD_PARCEL = new EntityId("p3");

    /** The shipment and the label of a parcel, and the orders with the payment of one. */
    public static final EntityId SHIPMENT = new EntityId("s1");
    public static final EntityId LABEL = new EntityId("l1");
    public static final EntityId ORDER = new EntityId("o1");
    public static final EntityId OTHER_ORDER = new EntityId("o2");
    public static final EntityId PAYMENT = new EntityId("pay1");

    /** The entities of the machines that a single test class declares. */
    public static final EntityId GATED_PARCEL = new EntityId("p");
    public static final EntityId PEER = new EntityId("peer");
    public static final EntityId TICKET = new EntityId("t");
    public static final EntityId TWIN = new EntityId("twin");
    public static final EntityId BOX = new EntityId("b1");
    public static final EntityId TAG = new EntityId("t1");

    /** The entities of a batch, and the one whose write fails. */
    public static final EntityId ELEMENT = new EntityId("a");
    public static final EntityId OTHER_ELEMENT = new EntityId("b");
    public static final EntityId FAILED_WRITE = new EntityId("f");

    /** The entities of the tests of the probes, named after the call each one is in. */
    public static final EntityId WITHOUT_INPUT = new EntityId("empty");
    public static final EntityId THREW = new EntityId("threw");
    public static final EntityId UNSCRIPTED = new EntityId("unscripted");

    /** Two entities whose writes overlap. */
    public static final EntityId SLOW = new EntityId("slow");
    public static final EntityId FAST = new EntityId("fast");

    /** The id of one of the many entities of a test that counts them. */
    public static EntityId numbered(int number) {
        return new EntityId("e" + number);
    }

    @Override
    public String toString() { return text; }
}
