package io.github.graphmaquina.maven;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.apache.maven.model.PluginExecution;

/**
 * The goals that run around one compilation, javac's among them, each with the plugin it belongs to and the phase that
 * plugin binds it to by default. The goals of this plugin and their phases are written in its descriptor as well,
 * {@code META-INF/maven/plugin.xml}, which is what Maven reads; a test compares the two. Those of the compiler are the
 * ones of maven-compiler-plugin 3.15.0.
 */
@RequiredArgsConstructor
enum PluginGoal {

    COMPILE(Coordinates.COMPILER_PLUGIN, DefaultPhase.COMPILE),
    TEST_COMPILE(Coordinates.COMPILER_PLUGIN, DefaultPhase.TEST_COMPILE),
    PREPARE(Coordinates.STATEGRAPH_PLUGIN, DefaultPhase.PROCESS_SOURCES),
    PREPARE_TEST(Coordinates.STATEGRAPH_PLUGIN, DefaultPhase.PROCESS_TEST_SOURCES),
    COMPLETE(Coordinates.STATEGRAPH_PLUGIN, DefaultPhase.COMPILE),
    COMPLETE_TEST(Coordinates.STATEGRAPH_PLUGIN, DefaultPhase.TEST_COMPILE);

    /**
     * The plugin this goal belongs to.
     *
     * @return maven-compiler-plugin or this plugin
     */
    @Getter(AccessLevel.PACKAGE)
    private final Coordinates plugin;

    /**
     * The phase the descriptor of the plugin binds this goal to, which is the phase of an execution that declares none.
     *
     * @return the default phase
     */
    @Getter(AccessLevel.PACKAGE)
    private final DefaultPhase defaultPhase;

    /** The position of this goal among those of {@code execution}, negative when the execution does not run it. */
    int positionIn(PluginExecution execution) {
        return execution.getGoals().indexOf(toString());
    }

    /** The phase {@code execution} runs this goal in: the one it declares, else the default phase of this goal. */
    Phase phaseIn(PluginExecution execution) {
        return execution.getPhase() == null ? defaultPhase.phase() : new Phase(execution.getPhase());
    }

    /** The goal, as a POM and the command line name it: maven-compiler-plugin in camel case, this plugin in kebab case. */
    @Override
    public String toString() {
        return (plugin == Coordinates.COMPILER_PLUGIN ? Spelling.camelCase(this) : Spelling.kebabCase(this)).toString();
    }
}
