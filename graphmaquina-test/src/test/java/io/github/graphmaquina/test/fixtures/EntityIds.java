package io.github.graphmaquina.test.fixtures;

/**
 * The ids by which the tests tell the entities of one machine apart. An id says which entity it is for the reader; a
 * test that needs a single entity takes the one of {@link TestDomain#entity}.
 */
public final class EntityIds {

    public static final String FIRST = "first";
    public static final String SECOND = "second";
    public static final String LATER = "later";
    public static final String ROOT = "root";
    public static final String CHILD = "child";
    public static final String ABSENT = "absent";

    /** The id two equal or equally named entities share, so that only their references tell them apart. */
    public static final String SAME = "same-id";

    /** The entity of a machine that is not the one the assertion is about. */
    public static final String FOREIGN = "other";

    /** The same, where the test also builds a twin of it. */
    public static final String STRANGER = "o";

    /** The watching entity a peer leads to. */
    public static final String OWNER = "owner";

    /** The parcel or payment of a test that has one. */
    public static final String PARCEL = "p1";

    /** The parcel or payment that starts from another state, or that belongs to somebody else. */
    public static final String OTHER_PARCEL = "p2";

    private EntityIds() { }
}
