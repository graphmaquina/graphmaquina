package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;

/** The directories the plugin gives each source set by convention, all of them under the build directory. */
@RequiredArgsConstructor
enum BuildLocation {

    /** Where the generated vocabulary is written: {@code generated/sources/graphmaquina/<sourceSet>}. */
    GENERATED_SOURCES("generated/sources/graphmaquina/", ""),

    /** The work directory of the generation and the compilation: {@code graphmaquina/<sourceSet>}. */
    WORK("graphmaquina/", ""),

    /** Where the diagrams are written: {@code dot}, in the work directory. */
    DIAGRAMS(WORK.prefix, "/dot");

    private final String prefix;
    private final String suffix;

    /** This directory for {@code sourceSet}, under the build directory of {@code project}. */
    Provider<Directory> of(Project project, SourceSet sourceSet) {
        return project.getLayout().getBuildDirectory().dir(prefix + sourceSet.getName() + suffix);
    }
}
