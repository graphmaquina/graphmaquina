package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;

import java.io.File;
import java.util.Collection;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The languages a Gradle build script is written in, each with the statements a refusal gives a user to paste into one.
 */
@RequiredArgsConstructor
enum BuildScriptLanguage {

    /** The Kotlin DSL. */
    KOTLIN("Kotlin", '"', "::class.java", "java.setSrcDirs(listOf<String>(%s))"),

    /** The Groovy DSL. Its strings between single quotes interpolate nothing. */
    GROOVY("Groovy", '\'', "", "java.srcDirs = [%s]");

    /** What the language is called, ahead of {@code DSL}. */
    private final String label;

    /** What a string literal starts and ends with. */
    private final char quote;

    /** What turns the name of a class into that class. */
    private final String classSuffix;

    /** The statement that replaces the java directories of a source set, with {@code %s} where the literals go. */
    private final String directoriesStatement;

    /**
     * What a user pastes inside the block of the source set: what {@code statement} answers for each language.
     */
    static String describeSourceSetBlock(Function<BuildScriptLanguage, String> statement) {
        StringBuilder block = new StringBuilder("inside the source set's block:");
        for (BuildScriptLanguage language : values()) {
            block.append(System.lineSeparator()).append("    ").append(language.label).append(" DSL: ")
                    .append(statement.apply(language));
        }
        return block.toString();
    }

    /**
     * The statement that adds the directory the generation task {@code generation} writes into back to the java
     * sources of a source set, from inside that source set's block. The class it names is fully qualified, and the rest
     * comes from the build script and that block, so it can be pasted into the block as it is.
     */
    String generatedSourcesStatement(TaskName generation) {
        return "java.source(objects.sourceDirectorySet(" + quote + StateGraphPlugin.LABEL + quote + ", " + quote
                + "StateGraph source" + quote + ").srcDir(tasks.named(" + quote + generation + quote + ", "
                + GenerateGraphApi.class.getName() + classSuffix + ").flatMap { it.sourcesOutput }))";
    }

    /** The statement that puts {@code directories} in place of the java directories of a source set. */
    String directoriesStatement(Collection<File> directories) {
        return directoriesStatement.formatted(
                directories.stream().map(this::quotedPath).collect(Collectors.joining(", ")));
    }

    /** The path of {@code directory} as a string literal that interpolates nothing. */
    private String quotedPath(File directory) {
        String escaped = directory.getPath().replace("\\", "\\\\").replace(String.valueOf(quote), "\\" + quote);
        return quote + (this == KOTLIN ? escaped.replace("$", "\\$") : escaped) + quote;
    }
}
