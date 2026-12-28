package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons that several test classes give when a state of the doc machine rejects a transition. */
@Getter
@RequiredArgsConstructor
public enum DocReasons implements RejectionReason {
    DRAFT_SUBMITTED("a draft is submitted"),
    DRAFT_SUBMITTED_OR_DISCARDED("a draft is submitted or discarded"),
    REVIEW_PUBLISHED("a review is published"),
    REVIEW_PUBLISHED_OR_SENT_BACK("a review is published or sent back"),
    IN_REVIEW("in review it is published or sent back"),
    PUBLICATION_ARCHIVED("a publication is archived"),
    PUBLISHED_ONLY_ARCHIVES("published only archives"),
    NOT_YET("not yet"),
    ALREADY_IN_REVIEW("it is in review already"),
    DOC_HELD("the doc is held"),
    OTHER_DOC_HELD("the other doc is held");

    private final String text;
}
