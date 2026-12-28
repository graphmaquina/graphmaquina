package io.github.graphmaquina.test.fixtures;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons with which the states of the fixture machines refuse a transition they have no edge for. */
@Getter
@RequiredArgsConstructor
public enum Policy implements RejectionReason {

    /** Said by NEW and by READY of a machine over {@link TestDomain.Id}. */
    PREPARE_FIRST("prepare first"),
    FINISH_ONLY("finish only"),

    /** Said by FAILED of the machine of {@link AutomaticDomain}. */
    FAILED_ONLY_FINISHES("a failed entity only finishes"),

    /** Said by READY of the graphs of {@link SnapshotGraphs}, in general and of PREPARE. */
    ONLY_PREPARE("only prepare"),
    PREPARE_BELONGS_TO_NEW("prepare belongs to NEW"),

    /** What a test puts in the place of those two, to see the difference recorded. */
    NO_RETURN("no way back"),
    ALREADY_PREPARED("already prepared"),

    /** Said by A and by B of {@link SnapshotGraphs#cycleGraph}. */
    ONLY_TO_B("a only goes to b"),
    B_IS_OPEN("b is open"),

    /** Said by A and by B of {@link SnapshotGraphs#asyncGuardGraph}. */
    ADVANCES_OR_SKIPS("a advances or skips"),
    B_ONLY_FINISHES("b only finishes"),

    /** Said by A and by B of {@link SnapshotGraphs#branchGraph}. */
    BRANCHES("a branches"),
    NO_WAY_BACK("b does not go back"),

    /** Said by DRAFT and by REVIEW of {@link SnapshotGraphs#submachineGraph}. */
    SUBMIT_THE_DRAFT("submit the draft"),
    REVIEW_DECIDES("the review decides"),

    /** Said by OPEN and by REVIEW of the machine of {@link TicketGraphFixture}. */
    SUBMIT_FIRST("submit first"),
    REVIEW_REQUIRED("review required"),

    /** Said by OPEN of the smallest graphs of {@link SnapshotGraphs}. */
    STAY_PUT("stay put"),

    /** Said by the states of a publication that wait for somebody to act. */
    PUBLISH_THE_TICKET("publish the ticket"),
    RETRY_EXPLICITLY("retry the publication explicitly"),
    CLOSE_THE_REJECTED("close the rejected ticket"),
    CLOSE_AFTER_REVIEW("close after manual review"),

    /** Said by the payment of {@link Checkout}, then by CART and by PAYING of its order. */
    CAPTURE_OR_DECLINE("capture or decline the authorization"),
    CHECK_OUT_FIRST("check the cart out first"),
    PAYMENT_DECIDES("the payment decides"),

    /** Said by PACKED and by SHIPPED of {@link Parcels}. */
    SHIP_FIRST("ship the parcel first"),
    DELIVER_OR_HOLD("deliver or hold the parcel"),

    /** For a state whose refusals no test reads. */
    UNREAD("x");

    private final String text;
}
