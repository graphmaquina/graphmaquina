package io.github.graphmaquina.maven;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The two compilations of a project, the goal of {@code maven-compiler-plugin} that runs each of them, and the
 * parameters each of them is configured and skipped by.
 *
 * <p>A StateGraph goal always belongs to exactly one of them: the {@code main} goals surround the execution of
 * {@code compiler:compile} that compiles the generated vocabulary, which the lifecycle of a {@code jar} names
 * {@code default-compile}, and the test goals surround that of {@code compiler:testCompile}, by default
 * {@code default-testCompile}. Reading the configuration of the execution that runs is what lets a goal say that the
 * compiler is going to read the manifest the generator is about to write, rather than assume it.</p>
 */
@Getter(AccessLevel.PACKAGE)
@RequiredArgsConstructor
enum CompilerExecution {

    /** The compilation of {@code src/main/java}, which {@code compiler:compile} runs. */
    MAIN("main", PluginGoal.COMPILE, PluginGoal.PREPARE, PluginGoal.COMPLETE, CompilerParameter.SKIP_MAIN,
        CompilerParameter.OUTPUT_DIRECTORY, CompilerParameter.GENERATED_SOURCES_DIRECTORY, CompilerParameter.INCLUDES,
        CompilerParameter.EXCLUDES),

    /** The compilation of {@code src/test/java}, which {@code compiler:testCompile} runs. */
    TEST("test", PluginGoal.TEST_COMPILE, PluginGoal.PREPARE_TEST, PluginGoal.COMPLETE_TEST,
        CompilerParameter.SKIP_TEST, CompilerParameter.TEST_OUTPUT_DIRECTORY,
        CompilerParameter.GENERATED_TEST_SOURCES_DIRECTORY, CompilerParameter.TEST_INCLUDES,
        CompilerParameter.TEST_EXCLUDES);

    @Getter(AccessLevel.NONE)
    private final String spelling;

    /**
     * The goal of {@code maven-compiler-plugin} that runs this compilation.
     *
     * @return {@code compile} or {@code testCompile}
     */
    private final PluginGoal goal;

    /**
     * The goal of this plugin that prepares this compilation, which has to run before javac.
     *
     * @return {@code prepare} or {@code prepare-test}
     */
    private final PluginGoal preparationGoal;

    /**
     * The goal of this plugin that completes this compilation, which has to run after javac.
     *
     * @return {@code complete} or {@code complete-test}
     */
    private final PluginGoal completionGoal;

    /**
     * The parameter of {@code maven-compiler-plugin} that switches this compilation off.
     *
     * @return the skip parameter
     */
    private final CompilerParameter skipParameter;

    /**
     * The parameter that names the directory this execution writes its classes into, which only the main one also reads
     * from a property.
     *
     * @return the class output parameter
     */
    private final CompilerParameter outputParameter;

    /**
     * The parameter this execution writes the sources of the annotation processor with. The two
     * javac executions name that directory differently, and a check that read one of them for both would both
     * miss a redirected test directory and refuse a legitimate main one.
     *
     * @return the generated-sources parameter
     */
    private final CompilerParameter generatedSourcesParameter;

    /**
     * The parameter that lists the patterns of the sources this execution compiles.
     *
     * @return the includes parameter
     */
    private final CompilerParameter includesParameter;

    /**
     * The parameter that lists the patterns of the sources this execution leaves out. The test
     * execution also leaves out those its {@code testIncrementalExcludes} match, which maven-compiler-plugin joins with
     * these.
     *
     * @return the excludes parameter
     */
    private final CompilerParameter excludesParameter;

    /** The source set this execution compiles, as the identity and the work directory of its compilation name it. */
    @Override
    public String toString() {
        return spelling;
    }
}
