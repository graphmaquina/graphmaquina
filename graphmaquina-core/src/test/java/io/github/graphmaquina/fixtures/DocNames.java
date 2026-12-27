package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;

/**
 * The names of the doc machine, each made from its constant: a test that gives a transition for a state, or a name
 * the machine lacks, does not compile.
 */
public final class DocNames {

    public static final StateName DRAFT = StateName.of(DocStatus.DRAFT);
    public static final StateName REVIEW = StateName.of(DocStatus.REVIEW);
    public static final StateName PUBLISHED = StateName.of(DocStatus.PUBLISHED);
    public static final StateName ARCHIVED = StateName.of(DocStatus.ARCHIVED);

    public static final TransitionName SUBMIT = TransitionName.of(DocTransition.SUBMIT);
    public static final TransitionName PUBLISH = TransitionName.of(DocTransition.PUBLISH);
    public static final TransitionName DISCARD = TransitionName.of(DocTransition.DISCARD);
    public static final TransitionName SEND_BACK = TransitionName.of(DocTransition.SEND_BACK);
    public static final TransitionName ARCHIVE = TransitionName.of(DocTransition.ARCHIVE);
    public static final TransitionName RETOUCH = TransitionName.of(DocTransition.RETOUCH);

    private DocNames() { }
}
