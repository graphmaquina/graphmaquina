package io.github.graphmaquina.maven;

import lombok.AccessLevel;
import lombok.Getter;

import java.util.Optional;

/**
 * The parameters of maven-compiler-plugin 3.15.0 this plugin reads: the element of the configuration that sets each
 * one, which {@link #toString} answers, and the property it is bound to, when it is bound to one. The element is the
 * name of the constant in camel case unless the constant says otherwise. A parameter looked up under a name the
 * compiler does not know would read as unset, and the check it feeds would pass without a word.
 */
enum CompilerParameter {

    RELEASE(Binding.ALIKE),
    TEST_RELEASE(Binding.ALIKE),
    SOURCE(Binding.ALIKE),
    TEST_SOURCE(Binding.ALIKE),
    TARGET(Binding.ALIKE),
    TEST_TARGET(Binding.ALIKE),
    ENCODING(new UserProperty("encoding")),
    PROC(Binding.ALIKE),
    DEBUG(Binding.ALIKE),
    DEBUGLEVEL(Binding.ALIKE),
    FAIL_ON_ERROR(Binding.ALIKE),
    USE_INCREMENTAL_COMPILATION(Binding.ALIKE),
    FORCE_LEGACY_JAVAC_API(Binding.ALIKE),
    FORCE_JAVAC_COMPILER_USE(Binding.ALIKE),
    EXECUTABLE(Binding.ALIKE),
    FORK(Binding.ALIKE),
    JDK_TOOLCHAIN(Binding.NONE),
    SKIP_MAIN(new UserProperty("maven.main.skip")),
    SKIP_TEST("skip", new UserProperty("maven.test.skip")),
    MULTI_RELEASE_OUTPUT(Binding.NONE),

    /** The class output of the main compilation. */
    OUTPUT_DIRECTORY(Binding.ALIKE),

    /** The class output of the test compilation: an element of the same name, which is bound to no property. */
    TEST_OUTPUT_DIRECTORY(OUTPUT_DIRECTORY),

    /** Where the annotation processors of the main compilation write their sources. */
    GENERATED_SOURCES_DIRECTORY(Binding.NONE),

    /** Where the annotation processors of the test compilation write their sources. */
    GENERATED_TEST_SOURCES_DIRECTORY(Binding.NONE),

    COMPILE_SOURCE_ROOTS(Binding.NONE),
    INCLUDES(Binding.NONE),
    TEST_INCLUDES(Binding.NONE),
    EXCLUDES(Binding.NONE),
    TEST_EXCLUDES(Binding.NONE),
    INCREMENTAL_EXCLUDES(Binding.NONE),
    TEST_INCREMENTAL_EXCLUDES(Binding.NONE),
    ANNOTATION_PROCESSOR_PATHS(Binding.NONE),
    ANNOTATION_PROCESSORS(Binding.NONE),
    COMPILER_ARGUMENTS(Binding.NONE),
    TEST_COMPILER_ARGUMENTS(Binding.NONE),
    COMPILER_ARGUMENT(Binding.NONE),
    TEST_COMPILER_ARGUMENT(Binding.NONE),
    COMPILER_ARGS(Binding.NONE);

    private final String spelling;

    /**
     * The property this parameter is bound to.
     *
     * @return the property, empty for a parameter that only the configuration sets
     */
    @Getter(AccessLevel.PACKAGE)
    private final Optional<UserProperty> property;

    CompilerParameter(Binding binding) {
        this.spelling = Spelling.camelCase(this).toString();
        this.property = binding == Binding.ALIKE
            ? Optional.of(new UserProperty("maven.compiler." + spelling))
            : Optional.empty();
    }

    CompilerParameter(UserProperty property) {
        this.spelling = Spelling.camelCase(this).toString();
        this.property = Optional.of(property);
    }

    CompilerParameter(String spelling, UserProperty property) {
        this.spelling = spelling;
        this.property = Optional.of(property);
    }

    /** A parameter that the element of {@code namesake} configures too, and that is bound to no property. */
    CompilerParameter(CompilerParameter namesake) {
        this.spelling = namesake.spelling;
        this.property = Optional.empty();
    }

    /** The start tag of the element that configures this parameter. */
    String describeTag() {
        return "<" + this + ">";
    }

    /** The element that gives this parameter {@code content}. */
    String describeElement(Object content) {
        return describeTag() + content + "</" + this + ">";
    }

    /** The advice to give this parameter {@code content} in the execution a refusal names, as a clause. */
    String describeAdvice(Object content) {
        return "Configure " + describeElement(content) + " for that execution";
    }

    /** The element that configures this parameter, without its angle brackets. */
    @Override
    public String toString() {
        return spelling;
    }

    /** How a parameter whose element is named as its constant is bound to a property. */
    private enum Binding {

        /** To none. */
        NONE,

        /** To the one of the compiler that ends with the name of the element. */
        ALIKE
    }
}
