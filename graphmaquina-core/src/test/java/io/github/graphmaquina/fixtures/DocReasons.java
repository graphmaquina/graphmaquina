package io.github.graphmaquina.fixtures;

/** The reasons that several test classes give when a state of the doc machine rejects a transition. */
public final class DocReasons {

    public static final String DRAFT_SUBMITTED = "a draft is submitted";
    public static final String DRAFT_SUBMITTED_OR_DISCARDED = "a draft is submitted or discarded";
    public static final String REVIEW_PUBLISHED = "a review is published";
    public static final String REVIEW_PUBLISHED_OR_SENT_BACK = "a review is published or sent back";
    public static final String IN_REVIEW = "in review it is published or sent back";
    public static final String PUBLICATION_ARCHIVED = "a publication is archived";
    public static final String PUBLISHED_ONLY_ARCHIVES = "published only archives";
    public static final String NOT_YET = "not yet";
    public static final String ALREADY_IN_REVIEW = "it is in review already";
    public static final String DOC_HELD = "the doc is held";
    public static final String OTHER_DOC_HELD = "the other doc is held";

    private DocReasons() { }
}
