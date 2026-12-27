package consumer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * What a failed assertion names after its {@link Context} when it is about one part of it, written out as a user reads
 * it. The parts with a state, a transition or an index in them are methods of {@link Context}.
 */
@Getter
@RequiredArgsConstructor
enum Part {

    JOURNAL(".journal"),
    RECORDS(".records"),
    REACTIONS(".reactions"),
    REJECTED(".rejected"),
    REJECTIONS(".rejections"),
    OUTCOME(".outcome"),
    FLOW(".flow"),
    TRAIL(".trail"),
    HOPS(".hops"),
    STARTS(".starts"),
    AUTOMATIC_STEPS(".automaticSteps"),
    AUTOMATIC_BLOCK(".automaticBlock"),
    TOPOLOGY(" topology"),
    AUTOMATIC(" automatic"),
    CALLS(" calls"),

    /** The variant an outcome was read as. */
    AS_APPLIED(" (applied)"),
    AS_FAILED(" (failed)"),
    AS_REJECTED(" (rejected)"),
    AS_IGNORED(" (ignored)");

    private final String text;
}
