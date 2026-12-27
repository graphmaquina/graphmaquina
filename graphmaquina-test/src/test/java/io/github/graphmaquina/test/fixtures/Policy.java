package io.github.graphmaquina.test.fixtures;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons with which the states of the fixture machines refuse a transition they have no edge for. */
@Getter
@RequiredArgsConstructor
public enum Policy {

    /** Said by NEW and by READY of a machine over {@link TestDomain.Id}. */
    PREPARE_FIRST("prepare first"),
    FINISH_ONLY("finish only"),

    /** Written by the library for a terminal state, whatever the machine. */
    DONE_IS_TERMINAL("terminal state DONE accepts no transitions"),
    FAILED_IS_TERMINAL("terminal state FAILED accepts no transitions"),

    /** Said by READY of the graphs of {@link SnapshotGraphs}, in general and of PREPARE. */
    ONLY_PREPARE("only prepare"),
    PREPARE_BELONGS_TO_NEW("prepare belongs to NEW"),

    /** Said by A and by B of {@link SnapshotGraphs#branchGraph}. */
    BRANCHES("a branches"),
    NO_WAY_BACK("b does not go back"),

    /** Said by OPEN of the machine of {@link TicketGraphFixture}. */
    SUBMIT_FIRST("submit first"),

    /** Said by OPEN of the smallest graphs of {@link SnapshotGraphs}. */
    STAY_PUT("stay put"),

    /** Said by the states of a publication that wait for somebody to act. */
    PUBLISH_THE_TICKET("publish the ticket"),
    RETRY_EXPLICITLY("retry the publication explicitly"),
    CLOSE_THE_REJECTED("close the rejected ticket"),
    CLOSE_AFTER_REVIEW("close after manual review"),

    /** For a state whose refusals no test reads. */
    UNREAD("x");

    private final String text;
}
