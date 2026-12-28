package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons that several test classes give for a refusal, where no fixture of one machine holds them. */
@Getter
@RequiredArgsConstructor
public enum SharedReasons implements RejectionReason {

    /** Where any text is one. */
    NO("no"),

    /** What is closed: a guard or a state that admits nothing. */
    CLOSED("closed"),

    /** The policy of a state, where any text is one. */
    WHY("why"),

    /** A guard named gate. */
    GATE_CLOSED("gate closed"),

    /** A state policy. */
    NOT_FROM_HERE("not from here"),

    /** The guard that refuses AUTO_APPROVE. */
    NOT_AUTOMATIC("not automatic"),
    NOT_READY("not ready"),
    REFUSAL("refused"),
    NO_REVIEWER("no reviewer"),
    NOTHING_TO_REVIEW("nothing to review"),
    OUT_OF_STOCK("out of stock"),
    CHILD_ONLY_GOES("a child only goes"),
    PARENT_ONLY_COMPLETES("a parent only completes"),

    /** The guard of a lane that is closed. */
    FAST_LANE_CLOSED("the fast lane is closed"),
    NEEDS_TITLE("a draft needs a title"),

    /** The policy of a parent's node that holds a child, in the tests of sub-machines. */
    WAIT_FOR_THE_CHILD("wait for the child"),

    /** The policy of the parent's node before that one. */
    ENTER_THE_CHILD("enter the child"),
    BLOCKED("blocked"),

    /** A text that a test of blank reasons gives. */
    BLANK(" "),

    /** A blank text of more than one space. */
    WIDER_BLANK("  ");

    private final String text;
}
