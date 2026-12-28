package io.github.graphmaquina.example.loan;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the loan machine declares for its refusals: first those of its states, then those of its guards. */
@Getter
@RequiredArgsConstructor
public enum LoanRefusal implements RejectionReason {

    BORROWED("a borrowed book is returned, marked overdue or reported lost"),
    OVERDUE("an overdue book is returned or reported lost"),
    CLOSED("the loan is closed"),
    PAST_DUE("the loan is past due"),
    /** The guard gives it through {@link DueLater}, which holds the due date: every refusal shares this constant. */
    NOT_DUE("the loan is not due"),
    READER_WAITING("a reader is waiting for the book"),
    HELD_FOR_COURSE("the book is held for a course");

    private final String text;
}
