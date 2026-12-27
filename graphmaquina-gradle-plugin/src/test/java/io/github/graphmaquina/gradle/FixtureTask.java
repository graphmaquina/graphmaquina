package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The tasks the tests ask the build of a fixture for, or look up in its result. The names of the plugin's tasks are its
 * public contract, so each is written out here and never taken from the plugin.
 */
@Getter
@RequiredArgsConstructor
enum FixtureTask implements BuildArgument {

    /** The plugin's own, for the source sets {@code main}, {@code test}, {@code extra} and {@code tools}. */
    GENERATE("generateStateGraphApi"),
    GENERATE_TEST("generateTestStateGraphApi"),
    GENERATE_EXTRA("generateExtraStateGraphApi"),
    GENERATE_TOOLS("generateToolsStateGraphApi"),
    EXPORT_DOT("exportStateGraphDot"),
    EXPORT_TEST_DOT("exportTestStateGraphDot"),
    LIST_EXPORTS("listStateGraphExports"),

    /** Those of Gradle and of its Java plugin. */
    TASKS("tasks"),
    JAVA_TOOLCHAINS("javaToolchains"),
    CLEAN("clean"),
    BUILD("build"),
    COMPILE_JAVA("compileJava"),
    COMPILE_TEST_JAVA("compileTestJava"),
    COMPILE_EXTRA_JAVA("compileExtraJava"),
    COMPILE_TOOLS_JAVA("compileToolsJava"),
    CLASSES("classes"),
    TEST_CLASSES("testClasses"),
    EXTRA_CLASSES("extraClasses"),
    TOOLS_CLASSES("toolsClasses"),
    JAR("jar"),
    SOURCES_JAR("sourcesJar"),
    JAVADOC("javadoc"),
    JAVADOC_JAR("javadocJar"),

    /** Those that the build script of {@link PluginFixture} registers. */
    PRINT_RUNTIME_CLASSPATH("printRuntimeClasspath"),
    PRINT_SOURCE_ROOTS("printSourceRoots"),
    PRINT_GENERATOR_LAUNCHER("printGeneratorLauncher"),
    PRINT_TEST_COMPILER_ARGS("printTestCompilerArgs"),
    RUN_SCENARIO("runScenario"),

    /** Those that a test appends to the build script. */
    PRINT_EXTRA_GENERATION("printExtraGeneration"),
    PRINT_GENERATOR_CLASSPATHS("printGeneratorClasspaths"),
    GENERATE_OTHER("generateOther"),
    REFERENCE("reference"),
    RUN_PUBLICATIONS("runPublications"),
    RUN_BOOKKEEPING("runBookkeeping");

    /** The name of the task, by which the command line asks for it. */
    private final String argument;

    /** The path of this task in the root project, by which the result of a build finds it. */
    String path() {
        return ":" + argument;
    }

    /** This task of {@code project}, in a multi-project build. */
    TaskPath in(CrossModuleProject project) {
        return new TaskPath(project, this);
    }

    /** One task of one project of a multi-project build, such as {@code :consumer:runScenario}. */
    record TaskPath(CrossModuleProject project, FixtureTask task) implements BuildArgument {

        /** The path of the task, by which the result of a build finds it. */
        String path() {
            return ":" + project.directory() + task.path();
        }

        @Override
        public String argument() {
            return path();
        }
    }
}
