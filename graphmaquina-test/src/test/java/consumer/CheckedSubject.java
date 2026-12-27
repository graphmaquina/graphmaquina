package consumer;

import lombok.RequiredArgsConstructor;

/** What a localized cast checks against a machine's key, with the refusal it gives written out. */
@RequiredArgsConstructor
enum CheckedSubject {

    OUTCOME("outcome"),
    RECORD("record");

    private final String nameText;

    /** The refusal of a subject whose {@code part} is {@code actual} where the machine's key names {@code expected}. */
    String notOfTheMachine(Property part, Object expected, Object actual) {
        return notOfTheMachine(part) + " expected " + expected + " but was " + actual;
    }

    /** How the refusal of a subject begins when its {@code part} is the one that differs. */
    String notOfTheMachine(Property part) {
        return nameText + " does not belong to the machine: " + part;
    }
}
