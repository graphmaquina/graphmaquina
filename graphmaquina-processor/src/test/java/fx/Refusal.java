package fx;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The reasons the machines and the guards of the source fixtures give. It is compiled with the tests, so each fixture
 * compiles against it without declaring it, and it stands in the package most of them do, whose sources name it
 * without an import; those of another package write {@code fx.Refusal}.
 */
@Getter
@RequiredArgsConstructor
public enum Refusal implements RejectionReason {
    DRAFT_SENT_TO_REVIEW("a draft is sent to review"),
    DRAFT_SENT("a draft is sent"),
    DRAFT_SUBMITTED("a draft is submitted"),
    DRAFT_PUBLISHED("a draft is published"),
    DRAFT_REVIEWED_FIRST("a draft is reviewed first"),
    DRAFT_NOT_ARCHIVED("a draft is not archived"),
    DRAFT_NEVER_ARCHIVED("a draft is never archived"),
    DRAFT_AGAIN("a draft again"),
    REVIEW_PUBLISHED("a review is published"),
    REVIEW_PUBLISHED_OR_SENT_BACK("a review is published or sent back"),
    REVIEW_PUBLISHED_OR_RETURNED("a review is published or returned"),
    REVIEW_ACCEPTED("a review is accepted"),
    REVIEW_APPROVED("a review is approved"),
    A_REVIEW_DECIDES("a review decides"),
    THE_REVIEW_DECIDES("the review decides"),
    PUBLISHED_ONLY_ARCHIVED("a published doc can only be archived"),
    PUBLISHED_ARCHIVED("a published document is archived"),
    PUBLISHED_SHELVED("a published doc is shelved"),
    PUBLICATION_RETIRED("a publication is retired"),
    PUBLICATION_RETIRED_BY_ARCHIVE("a publication is retired by the archive"),
    ARCHIVED_FROZEN("archived docs are frozen"),
    DOC_MOVES_ON("a doc moves on"),
    DOC_IN_WORK_MOVES_FORWARD("a doc in work moves forward"),
    PUBLISH_BEFORE_FINISHING("publish before finishing"),
    RELEASE_BEFORE_FINISHING("release before finishing"),
    SUBMIT_FIRST("submit first"),
    PUBLISH_NEXT("publish next"),
    PUBLISH_IT_FIRST("publish it first"),
    ONLY_PUBLISH("only publish"),
    DOC_FINISHED("a doc is finished"),
    PAGE_FINISHED("a page is finished"),
    PAGES_DECIDE("the pages decide"),
    PAGES_DECIDE_PUBLICATION("the pages decide when a review is published"),
    PART_FINISHED("a part is finished"),
    PARTS_DECIDE("the parts decide"),
    NOTE_FILED("a note is filed"),
    THING_FINISHED("a thing is finished"),
    INTERFACE_FINISHED("an interface is finished"),
    ORDER_PAID("a new order is paid"),
    ORDER_PAID_OR_CANCELLED("a new order is paid or cancelled"),
    ORDER_APPROVED("an order is approved"),
    ORDER_SUBMITTED_FIRST("an order is submitted first"),
    BILL_SETTLED("a bill is settled"),
    ARCHIVED_BILL_CANCELLED("an archived bill is cancelled"),
    CASE_CLOSED("an open case is closed"),
    REFUND_CLOSED("an open refund is closed"),
    TICKET_CLOSED("an open ticket is closed"),
    TICKET_PUBLISHED("publish the ticket"),
    PUBLICATION_RETRIED("retry the publication explicitly"),
    REJECTED_TICKET_CLOSED("close the rejected ticket"),
    CLOSED_AFTER_REVIEW("close after manual review"),
    BOOKING_REQUESTED_FIRST("a booking is requested first"),
    DEPOSIT_DECIDES("the deposit decides"),
    BALANCE_DECIDES("the balance decides"),
    PAYMENT_DECIDES("the payment decides"),
    PAYMENT_CAPTURED_OR_DECLINED("a payment is captured or declined"),
    CHILD_DECIDES("the child decides"),
    OTHER_CHILD_DECIDES("the other child decides"),
    LEAF_DECIDES("the leaf decides"),
    STARTER_ENTERED_OR_FINISHED("enter or finish the starter"),
    FINISH("finish"),
    IT_IS_FINISHED("it is finished"),
    NOT_APPROVED("not approved"),
    NOT_ACCEPTED("not accepted"),
    REVIEW_NOT_DONE("the review is not done"),
    REVIEW_APPROVES("the review approves"),
    ALREADY_A_MOVE("already a move"),
    ALREADY_DECLARED("already declared"),
    BORROWED("borrowed from another machine"),
    AGAIN("again"),
    NEVER("never"),
    NO("no"),
    NESTED("nested"),
    ELSEWHERE("elsewhere");

    private final String text;
}
