package consumer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * What a failed assertion names after its {@link Context} when it is about one part of it: a member, a state, an edge
 * or an entry, written out as a user reads it.
 */
@Getter
@RequiredArgsConstructor
enum Part {

    JOURNAL(".journal"),
    RECORDS(".records"),
    REACTIONS(".reactions"),
    REJECTIONS(".rejections"),
    FLOW(".flow"),
    STARTS(".starts"),
    AUTOMATIC_STEPS(".automaticSteps"),
    NESTED_REACTION("[0].outcome.reactions[0]"),
    TOPOLOGY(" topology"),
    NEW_STATE(" NEW"),
    NEW_AUTOMATIC(" NEW automatic"),
    PREPARE_EDGE(" NEW -PREPARE->"),
    RECOVER_EDGE(" NEW -RECOVER->"),
    ABANDON_EDGE(" NEW -ABANDON->"),
    PUBLISH_EDGE(" READY -PUBLISH->"),
    REVIEW_SUBMACHINE(" submachine REVIEW"),
    WAITING_WATCH(" watch WAITING"),
    FIRST_HOP(".hops for Parcel/Spot[0]");

    private final String text;
}
