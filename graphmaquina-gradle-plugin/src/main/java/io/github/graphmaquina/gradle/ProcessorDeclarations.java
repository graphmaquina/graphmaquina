package io.github.graphmaquina.gradle;

import org.gradle.api.Project;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.DependencySet;
import org.gradle.api.artifacts.ProjectDependency;
import org.gradle.api.tasks.SourceSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Whether one source set takes part, from the StateGraph processor declarations of its annotation processor
 * configuration.
 *
 * <p>Every declared dependency is counted by its coordinates as it is added and uncounted as it is removed,
 * so the answer is read from values and resolves nothing, and a declaration the build removes again no
 * longer counts. While the build is being configured, the answer follows the declarations as they stand:
 * the declaration may be the last line of the build script, and something may ask before it is read. The
 * task graph then settles the answer, once and for the rest of the build: resolving the dependencies of the
 * compilation or of the generation calls {@link #settle()}. A dependency that a {@code defaultDependencies}
 * or {@code withDependencies} action only adds when javac's processor path is resolved, which is after the
 * graph was built, therefore cannot change what the compilation's lifecycle does halfway through.</p>
 */
final class ProcessorDeclarations {

    /** The coordinates of every declared dependency that has them, once per declaration. */
    private final List<Coordinates> declared = new ArrayList<>();

    /** The settled answer, or nothing while the task graph has not asked yet. */
    private Optional<Boolean> settled = Optional.empty();

    private ProcessorDeclarations() {
    }

    /**
     * The StateGraph processor declarations of the annotation processor configuration of {@code sourceSet}, those
     * it inherits from the configurations it extends included, counted as the build declares and removes
     * dependencies there.
     */
    static ProcessorDeclarations of(Project project, SourceSet sourceSet) {
        ProcessorDeclarations declarations = new ProcessorDeclarations();
        DependencySet dependencies = project.getConfigurations()
                .getByName(sourceSet.getAnnotationProcessorConfigurationName()).getAllDependencies();
        dependencies.all(declarations::added);
        dependencies.whenObjectRemoved(declarations::removed);
        return declarations;
    }

    /**
     * How one declared dependency is named for that check: by its coordinates, except that a project dependency
     * answers with the StateGraph group, since a project named {@code graphmaquina-processor} is this very
     * processor built from source, whatever group the build including it declares. A dependency without a group, as
     * one on a file is, has no coordinates.
     */
    private static Optional<Coordinates> coordinates(Dependency dependency) {
        Optional<Coordinates.Group> group = dependency instanceof ProjectDependency
                ? Optional.of(Coordinates.PROCESSOR.group())
                : Optional.ofNullable(dependency.getGroup()).map(Coordinates.Group::new);
        return group.map((Coordinates.Group given) ->
                new Coordinates(given, new Coordinates.Name(dependency.getName())));
    }

    /** The condition a skipped generation task names, which is the declaration it is waiting for. */
    static String participationReason(SourceSet sourceSet) {
        return "the " + sourceSet.getName() + " source set declares " + Coordinates.PROCESSOR + " in "
                + sourceSet.getAnnotationProcessorConfigurationName();
    }

    synchronized void added(Dependency dependency) {
        coordinates(dependency).ifPresent(declared::add);
    }

    synchronized void removed(Dependency dependency) {
        coordinates(dependency).ifPresent(declared::remove);
    }

    /** Whether the source set takes part: the settled answer, or the declarations as they stand. */
    synchronized boolean takesPart() {
        return settled.orElseGet(() -> declared.contains(Coordinates.PROCESSOR));
    }

    /** Settles the answer unless the task graph already settled it, and returns it. */
    synchronized boolean settle() {
        boolean answer = takesPart();
        settled = Optional.of(answer);
        return answer;
    }
}
