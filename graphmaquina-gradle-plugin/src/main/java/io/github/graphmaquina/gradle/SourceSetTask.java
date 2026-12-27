package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;
import org.gradle.api.Task;
import org.gradle.api.tasks.SourceSet;

/** The tasks the plugin registers for every source set: how each is named, and how {@code gradle tasks} lists it. */
@RequiredArgsConstructor
enum SourceSetTask {

    /** {@code generateStateGraphApi}, and {@code generate<SourceSet>StateGraphApi} for any other than {@code main}. */
    GENERATE("StateGraphApi", "Generates the StateGraph API sources for the '%s' source set."),

    /** {@code exportStateGraphDot}, and {@code export<SourceSet>StateGraphDot} for any other than {@code main}. */
    EXPORT("StateGraphDot", "Writes the Graphviz DOT of every StateGraph machine of the '%s' source set."),

    /** {@code listStateGraphExports}, and {@code list<SourceSet>StateGraphExports} for any other than {@code main}. */
    LIST("StateGraphExports", "Prints the StateGraph export index of every compile classpath entry of the '%s' source"
            + " set that publishes one.");

    /** What the name of the task ends with, after its verb, which is the name of the constant, and its source set. */
    private final String nameSuffix;

    /** What the task does, with {@code %s} where the name of its source set goes. */
    private final String description;

    /** The name of this task for {@code sourceSet}. */
    TaskName in(SourceSet sourceSet) {
        return new TaskName(sourceSet.getTaskName(Spelling.kebabCase(this).toString(), nameSuffix));
    }

    /** Lists {@code task}, which is this task for {@code sourceSet}, under the heading of the plugin. */
    void describe(Task task, SourceSet sourceSet) {
        task.setGroup(StateGraphPlugin.LABEL);
        task.setDescription(description.formatted(sourceSet.getName()));
    }
}
