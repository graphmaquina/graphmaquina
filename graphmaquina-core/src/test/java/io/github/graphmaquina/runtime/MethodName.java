package io.github.graphmaquina.runtime;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** A method that the tests look for by its name, which javac does not check, in the listing of a compiled class. */
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum MethodName {

    ADMIT("admit"),
    ADMITTED("admitted"),
    APPLY("apply"),
    CASCADE("cascade"),
    CASCADE_ALL("cascadeAll"),
    CASCADE_EACH("cascadeEach"),
    CASCADE_KEY_FOR("cascadeKeyFor"),
    CHECK("check"),
    REF_OF("refOf"),
    REQUIRE_CHECK_MAY_START("requireCheckMayStart"),
    STATE_OF("stateOf"),
    STEP_AND_COMMIT("stepAndCommit"),
    SYNC_VERDICT("syncVerdict"),
    TEST("test");

    private final String value;

    /** The name and an opening parenthesis, as a declaration writes them before the parameters. */
    String declaration() {
        return value + "(";
    }

    /** {@link #declaration()} up to the type of the first parameter, which tells an overload. */
    String declaration(Class<?> firstParameter) {
        return declaration() + firstParameter.getName();
    }
}
