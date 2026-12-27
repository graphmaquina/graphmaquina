package consumer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The variant of a sealed answer, with the name a failed assertion reports for it written out. */
@Getter
@RequiredArgsConstructor
enum Variant {

    OK("Ok"),
    FAILED("Failed"),
    PASS("Pass"),
    REJECT("Reject"),
    DONE("Done"),
    ABORTED("Aborted"),
    ELIGIBLE("Eligible"),
    INELIGIBLE("Ineligible"),
    CHOSEN("Chosen"),
    NONE_ADMITTED("NoneAdmitted");

    private final String text;
}
