package io.github.graphmaquina.gradle;

import java.util.Objects;

/**
 * The members of the JSON requests the generator reads. {@link #toString()} answers the name a member has in the
 * document, the constant's in camel case. The names are copies: {@code ManifestCodec}, in
 * {@code graphmaquina-codegen}, owns them.
 */
enum RequestMember {

    /** The directory the compilation belongs to. */
    PROJECT_DIRECTORY,

    /** The original sources: source roots or files. */
    SOURCES,

    /** The classpath the operation reads. */
    CLASSPATH,

    /** Where the generated vocabulary is written. */
    SOURCES_OUTPUT,

    /** Where the annotation processor writes its own sources. */
    PROCESSOR_SOURCES_OUTPUT,

    /** Where javac writes the classes. */
    CLASSES_OUTPUT,

    /** Where the manifests and the inventories of the compilation live. */
    WORK_DIRECTORY,

    /** The identity of the compilation. */
    COMPILATION_ID,

    /** The Java release of the sources, a number, when it is known. */
    RELEASE,

    /** The charset of the sources, when the compilation names one. */
    ENCODING,

    /** Where the diagrams are written. */
    OUTPUT_DIRECTORY;

    /**
     * {@code value}, which a request must have for this member.
     *
     * @throws NullPointerException naming this member, if there is none
     */
    <T> T require(T value) {
        return Objects.requireNonNull(value, toString());
    }

    @Override
    public String toString() {
        return Spelling.camelCase(this).toString();
    }
}
