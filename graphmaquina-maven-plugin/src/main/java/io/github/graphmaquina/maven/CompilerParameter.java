package io.github.graphmaquina.maven;

import lombok.AccessLevel;
import lombok.Getter;

import java.util.Optional;

/**
 * The parameters of maven-compiler-plugin 3.15.0 this plugin reads: the element of the configuration that sets each
 * one, which {@link #toString} answers, and the property it is bound to, when it is bound to one. A parameter looked up
 * under a name the compiler does not know would read as unset, and the check it feeds would pass without a word.
 */
enum CompilerParameter {

    RELEASE("release", "maven.compiler.release"),
    TEST_RELEASE("testRelease", "maven.compiler.testRelease"),
    SOURCE("source", "maven.compiler.source"),
    TEST_SOURCE("testSource", "maven.compiler.testSource"),
    TARGET("target", "maven.compiler.target"),
    TEST_TARGET("testTarget", "maven.compiler.testTarget"),
    ENCODING("encoding", "encoding"),
    PROC("proc", "maven.compiler.proc"),
    DEBUG("debug", "maven.compiler.debug"),
    DEBUG_LEVEL("debuglevel", "maven.compiler.debuglevel"),
    FAIL_ON_ERROR("failOnError", "maven.compiler.failOnError"),
    USE_INCREMENTAL_COMPILATION("useIncrementalCompilation", "maven.compiler.useIncrementalCompilation"),
    FORCE_LEGACY_JAVAC_API("forceLegacyJavacApi", "maven.compiler.forceLegacyJavacApi"),
    FORCE_JAVAC_COMPILER_USE("forceJavacCompilerUse", "maven.compiler.forceJavacCompilerUse"),
    EXECUTABLE("executable", "maven.compiler.executable"),
    FORK("fork", "maven.compiler.fork"),
    JDK_TOOLCHAIN("jdkToolchain"),
    SKIP_MAIN("skipMain", "maven.main.skip"),
    SKIP_TEST("skip", "maven.test.skip"),
    MULTI_RELEASE_OUTPUT("multiReleaseOutput"),

    /** The class output of the main compilation. */
    OUTPUT_DIRECTORY("outputDirectory", "maven.compiler.outputDirectory"),

    /** The class output of the test compilation: an element of the same name, which is bound to no property. */
    TEST_OUTPUT_DIRECTORY("outputDirectory"),

    /** Where the annotation processors of the main compilation write their sources. */
    GENERATED_SOURCES_DIRECTORY("generatedSourcesDirectory"),

    /** Where the annotation processors of the test compilation write their sources. */
    GENERATED_TEST_SOURCES_DIRECTORY("generatedTestSourcesDirectory"),

    COMPILE_SOURCE_ROOTS("compileSourceRoots"),
    INCLUDES("includes"),
    TEST_INCLUDES("testIncludes"),
    EXCLUDES("excludes"),
    TEST_EXCLUDES("testExcludes"),
    INCREMENTAL_EXCLUDES("incrementalExcludes"),
    TEST_INCREMENTAL_EXCLUDES("testIncrementalExcludes"),
    ANNOTATION_PROCESSOR_PATHS("annotationProcessorPaths"),
    ANNOTATION_PROCESSORS("annotationProcessors"),
    COMPILER_ARGUMENTS("compilerArguments"),
    TEST_COMPILER_ARGUMENTS("testCompilerArguments"),
    COMPILER_ARGUMENT("compilerArgument"),
    TEST_COMPILER_ARGUMENT("testCompilerArgument"),
    COMPILER_ARGS("compilerArgs");

    private final String spelling;

    /**
     * The property this parameter is bound to.
     *
     * @return the property, empty for a parameter that only the configuration sets
     */
    @Getter(AccessLevel.PACKAGE)
    private final Optional<UserProperty> property;

    CompilerParameter(String spelling) {
        this.spelling = spelling;
        this.property = Optional.empty();
    }

    CompilerParameter(String spelling, String propertySpelling) {
        this.spelling = spelling;
        this.property = Optional.of(new UserProperty(propertySpelling));
    }

    /** The element that configures this parameter, without its angle brackets. */
    @Override
    public String toString() {
        return spelling;
    }
}
