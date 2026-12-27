package io.github.graphmaquina.maven;

import lombok.NonNull;
import org.apache.maven.lifecycle.DefaultLifecycles;
import org.apache.maven.lifecycle.Lifecycle;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Where the executions of {@code maven-compiler-plugin} run in the lifecycles of a build, against the StateGraph goals
 * that surround one compilation: which executions of the compiler goal the default lifecycle runs, why it runs none,
 * and whether javac runs between the preparation and the completion of its compilation, in the order Maven runs the
 * executions of a lifecycle.
 */
final class CompilerExecutionOrder {

    /** The lifecycle that holds the phases of the StateGraph goals and of the compilations they surround. */
    private static final LifecycleId DEFAULT_LIFECYCLE = new LifecycleId("default");

    private CompilerExecutionOrder() {
    }

    /**
     * Why the default lifecycle of {@code project} runs no execution of the compiler goal of {@code execution}, which
     * makes this compilation one the build switches off.
     *
     * @param project the project being built
     * @param execution the compilation the calling goal belongs to
     * @param lifecycles the lifecycles of this build
     * @return the reason, naming every execution of the goal and the phase it is bound to; empty when one runs
     */
    static Optional<String> idleReason(MavenProject project, CompilerExecution execution,
            DefaultLifecycles lifecycles) {
        if (!running(project, execution, lifecycles).isEmpty()) {
            return Optional.empty();
        }
        List<String> bindings = new ArrayList<>();
        Plugin compiler = project.getPlugin(execution.goal().plugin().toString());
        if (compiler != null) {
            for (PluginExecution candidate : compiler.getExecutions()) {
                if (execution.goal().positionIn(candidate) >= 0) {
                    Phase phase = execution.goal().phaseIn(candidate);
                    Lifecycle lifecycle = lifecycles.get(phase.value());
                    bindings.add(candidate.getId() + " is bound to " + phase + (lifecycle == null
                        ? ", which is no phase of a lifecycle"
                        : ", a phase of the " + lifecycle.getId() + " lifecycle"));
                }
            }
        }
        return Optional.of(describeMissing(execution)
            + (bindings.isEmpty() ? "" : ", as " + String.join(", and ", bindings)));
    }

    /**
     * Says that {@code consequence}, what becomes of a compilation that fails or publishes nothing, comes once the
     * outputs of the previous one are lost.
     */
    static String describeLoss(String consequence) {
        return consequence + ", after the preparation retired the outputs of the previous compilation.";
    }

    /** Says that the default lifecycle runs no execution of the compiler goal of {@code execution}. */
    static String describeMissing(CompilerExecution execution) {
        return "maven-compiler-plugin runs no execution of its " + execution.goal() + " goal in the default lifecycle"
            + " of this project";
    }

    /**
     * The executions of the compiler goal of {@code execution} that the default lifecycle of {@code project} runs, in
     * the order of the project model: those bound to a phase of that lifecycle, which holds the phases of the
     * StateGraph goals. Maven runs no execution bound to anything else, {@code none} included, binds one that names
     * no phase to the default phase of its goal, and runs one bound to a phase of another lifecycle, such as
     * {@code pre-site} or {@code clean}, only when the build invokes that lifecycle, before or after the default one,
     * never between the preparation and the completion of a compilation.
     */
    static List<PluginExecution> running(MavenProject project, CompilerExecution execution,
            DefaultLifecycles lifecycles) {
        Plugin compiler = project.getPlugin(execution.goal().plugin().toString());
        List<PluginExecution> running = new ArrayList<>();
        if (compiler == null) {
            return running;
        }
        for (PluginExecution candidate : compiler.getExecutions()) {
            Lifecycle lifecycle = lifecycles.get(execution.goal().phaseIn(candidate).value());
            if (execution.goal().positionIn(candidate) >= 0 && lifecycle != null
                    && new LifecycleId(lifecycle.getId()).equals(DEFAULT_LIFECYCLE)) {
                running.add(candidate);
            }
        }
        return running;
    }

    /**
     * Refuses a compilation whose javac would not run between the preparation and the completion of this compilation.
     *
     * <p>Maven runs the phases of a lifecycle in their order, and within one phase the executions bound to it by their
     * priority, then in the order of their plugins in the project model, then in the order their plugin declares them:
     * maven-core 3.9.12 gives the executions the lifecycle of the packaging binds, such as {@code default-compile}, a
     * priority below zero, and the others zero. An execution of the compiler a POM adds itself and binds to the phase
     * of {@code complete} therefore runs after it when graphmaquina-maven-plugin is declared first, and one bound to an
     * earlier phase than {@code prepare}, or to its phase with maven-compiler-plugin declared first, runs before it.
     * Either way the completion finds nothing javac compiled, after the preparation retired the outputs of the
     * previous compilation. Executions bound to no phase of a lifecycle never run and are not compared, nor are two
     * bound to phases of different lifecycles.</p>
     *
     * @param execution the compilation the calling goal belongs to
     * @param id the id of the execution of the compiler this compilation is read from
     * @param project the project being built, whose model orders the executions
     * @param lifecycles the lifecycles of this build, whose phases order the executions bound to them
     * @throws MojoExecutionException naming both executions, their phases and the order that fixes it
     */
    static void requireCompilerBetweenPreparationAndCompletion(CompilerExecution execution, ExecutionId id,
            MavenProject project, DefaultLifecycles lifecycles) throws MojoExecutionException {
        List<Step> preparations = steps(project, lifecycles, execution.preparationGoal());
        List<Step> completions = steps(project, lifecycles, execution.completionGoal());
        for (Step javac : steps(project, lifecycles, execution.goal())) {
            if (!javac.id().equals(id)) {
                continue;
            }
            String order = " " + Coordinates.COMPILER_PLUGIN.artifact() + " before "
                + Coordinates.STATEGRAPH_PLUGIN.artifact() + " in the <plugins> of the build.";
            String remedy = completions.isEmpty() || javac.phase().equals(completions.get(0).phase())
                ? "Declare" + order
                : "Bind " + id + " to the phase " + completions.get(0).phase() + ", which "
                    + completions.get(0).id() + " runs in, and declare" + order;
            for (Step preparation : preparations) {
                if (javac.comparable(preparation) && javac.runsBefore(preparation)) {
                    throw outOfOrder(javac, preparation, ", so the preparation would retire what javac"
                        + " compiled, and the completion would find nothing to publish. " + remedy);
                }
            }
            for (Step completion : completions) {
                if (javac.comparable(completion) && completion.runsBefore(javac)) {
                    throw outOfOrder(javac, completion,
                        describeLoss(", so the completion would find nothing javac compiled") + " " + remedy);
                }
            }
        }
    }

    /**
     * The refusal of a javac that runs on the wrong side of {@code step}: before the preparation of this compilation,
     * or after its completion.
     */
    private static MojoExecutionException outOfOrder(Step javac, Step step, String consequence) {
        boolean early = javac.runsBefore(step);
        String reason = javac.phase().equals(step.phase())
            ? ": within one phase, Maven runs the executions a POM adds in the order their plugins are declared, after"
                + " those the lifecycle of the packaging binds"
            : ": Maven runs the phase " + (early ? javac.phase() + " before " + step.phase()
                : step.phase() + " before " + javac.phase());
        return new MojoExecutionException(javac.describeIn(Coordinates.COMPILER_PLUGIN) + ", runs "
            + (early ? "before " : "after ") + step.describeIn(Coordinates.STATEGRAPH_PLUGIN) + ", which "
            + (early ? "prepares" : "completes") + " this compilation" + reason + consequence);
    }

    /**
     * Where in the build every running execution of {@code goal} runs, in the order of the project model, an execution
     * that declares no phase being bound to the default phase of the goal.
     */
    private static List<Step> steps(MavenProject project, DefaultLifecycles lifecycles, PluginGoal goal) {
        List<Step> steps = new ArrayList<>();
        List<Plugin> plugins = project.getBuild().getPlugins();
        for (int plugin = 0; plugin < plugins.size(); plugin++) {
            if (!plugins.get(plugin).getKey().equals(goal.plugin().toString())) {
                continue;
            }
            List<PluginExecution> executions = plugins.get(plugin).getExecutions();
            for (int position = 0; position < executions.size(); position++) {
                PluginExecution candidate = executions.get(position);
                Phase phase = goal.phaseIn(candidate);
                Lifecycle lifecycle = lifecycles.get(phase.value());
                int goalPosition = goal.positionIn(candidate);
                if (lifecycle != null && goalPosition >= 0) {
                    steps.add(new Step(new ExecutionId(candidate.getId()), phase, new LifecycleId(lifecycle.getId()),
                        lifecycle.getPhases().indexOf(phase.value()), candidate.getPriority(), plugin, position,
                        goalPosition));
                }
            }
        }
        return steps;
    }

    /**
     * Where one goal of one execution runs in the build, in the terms Maven orders the executions of a lifecycle by.
     *
     * @param id the id of the execution
     * @param phase the phase it is bound to
     * @param lifecycle the id of the lifecycle that phase belongs to
     * @param phaseIndex the position of that phase in its lifecycle
     * @param priority the priority of the execution, below zero for the executions the packaging binds
     * @param plugin the position of its plugin among the plugins of the project model
     * @param execution the position of the execution among those of its plugin
     * @param goal the position of the goal among those of the execution
     */
    private record Step(ExecutionId id, Phase phase, LifecycleId lifecycle, int phaseIndex, int priority, int plugin,
            int execution, int goal) {

        /** Names, in a message, the execution of {@code owner} this step belongs to, and its phase. */
        String describeIn(Coordinates owner) {
            return id.describeIn(owner) + ", bound to " + phase;
        }

        /** Whether this step and {@code other} belong to one lifecycle, the only steps Maven orders. */
        boolean comparable(Step other) {
            return lifecycle.equals(other.lifecycle);
        }

        /** Whether Maven runs this step before {@code other}, which belongs to the same lifecycle. */
        boolean runsBefore(Step other) {
            return Comparator.comparingInt(Step::phaseIndex).thenComparingInt(Step::priority)
                .thenComparingInt(Step::plugin).thenComparingInt(Step::execution).thenComparingInt(Step::goal)
                .compare(this, other) < 0;
        }
    }

    /**
     * The id of a lifecycle, such as {@code default} or {@code site}, which is no phase of it.
     *
     * @param value the id, as Maven names the lifecycle
     */
    private record LifecycleId(@NonNull String value) {

        @Override
        public String toString() {
            return value;
        }
    }
}
