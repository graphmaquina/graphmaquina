package io.github.graphmaquina.maven;

import io.github.graphmaquina.maven.GeneratorContract.RequestMember;
import lombok.NonNull;

import java.nio.file.Path;
import java.util.List;

/**
 * The requests this plugin writes for the generator, as the flat JSON objects its manifest codec documents. They are
 * written here rather than through that codec: this plugin depends on the documented JSON shape, not on the
 * {@code graphmaquina-codegen} classes. Strings are written as UTF-8 text with only the escapes JSON requires — a
 * quote, a backslash and every character below {@code U+0020} — so a path carrying spaces, quotes, backslashes or
 * non-ASCII characters round-trips exactly.
 */
final class RequestDocument {

    private RequestDocument() {
    }

    /**
     * Renders {@code request} as the flat JSON object documented by the generator's manifest codec: the eight
     * members every request carries, then the release and the encoding of the compilation when they are known, in
     * the order the codec lists them.
     *
     * @param request the values of the request
     * @return the JSON document, ending with a newline
     */
    static String renderGeneration(@NonNull StateGraphMojo.Request request) {
        StringBuilder json = new StringBuilder(512);
        json.append("{\n");
        member(json, RequestMember.PROJECT_DIRECTORY, request.projectDirectory().getAbsolutePath()).append(",\n");
        array(json, RequestMember.SOURCES, request.sources()).append(",\n");
        array(json, RequestMember.CLASSPATH, request.classpath()).append(",\n");
        member(json, RequestMember.SOURCES_OUTPUT, request.sourcesOutput().toString()).append(",\n");
        member(json, RequestMember.PROCESSOR_SOURCES_OUTPUT, request.processorSourcesOutput().toString()).append(",\n");
        member(json, RequestMember.CLASSES_OUTPUT, request.classesOutput().toString()).append(",\n");
        member(json, RequestMember.WORK_DIRECTORY, request.workDirectory().toString()).append(",\n");
        member(json, RequestMember.COMPILATION_ID, request.compilationId().toString());
        if (request.release().isPresent()) {
            json.append(",\n  ");
            string(json, RequestMember.RELEASE.toString()).append(": ").append(request.release().get().intValue());
        }
        if (request.encoding().isPresent()) {
            json.append(",\n");
            member(json, RequestMember.ENCODING, request.encoding().get().toString());
        }
        json.append("\n}\n");
        return json.toString();
    }

    /**
     * Renders the request of the generator's {@code export-dot} operation as the flat JSON object its manifest codec
     * documents: the class output of the compilation, its runtime classpath and the directory of the diagrams, in that
     * order.
     *
     * @param classesOutput where javac wrote the classes of the compilation, its published index among them
     * @param classpath the runtime classpath of the compilation
     * @param outputDirectory where the diagrams are written
     * @return the JSON document, ending with a newline
     */
    static String renderExport(@NonNull Path classesOutput, @NonNull List<Path> classpath,
            @NonNull Path outputDirectory) {
        StringBuilder json = new StringBuilder(256);
        json.append("{\n");
        member(json, RequestMember.CLASSES_OUTPUT, classesOutput.toString()).append(",\n");
        array(json, RequestMember.CLASSPATH, classpath).append(",\n");
        member(json, RequestMember.OUTPUT_DIRECTORY, outputDirectory.toString());
        json.append("\n}\n");
        return json.toString();
    }

    /**
     * Renders the request of the generator's {@code list-exports} operation as the flat JSON object its manifest codec
     * documents: the one member {@code classpath}.
     *
     * @param classpath the classpath entries whose export indexes the operation reports
     * @return the JSON document, ending with a newline
     */
    static String renderList(@NonNull List<Path> classpath) {
        StringBuilder json = new StringBuilder(256);
        json.append("{\n");
        array(json, RequestMember.CLASSPATH, classpath);
        json.append("\n}\n");
        return json.toString();
    }

    private static StringBuilder member(StringBuilder json, RequestMember name, String text) {
        json.append("  ");
        string(json, name.toString()).append(": ");
        return string(json, text);
    }

    private static StringBuilder array(StringBuilder json, RequestMember name, List<Path> values) {
        json.append("  ");
        string(json, name.toString()).append(": [");
        for (int index = 0; index < values.size(); index++) {
            json.append(index == 0 ? "\n    " : ",\n    ");
            string(json, values.get(index).toString());
        }
        return json.append(values.isEmpty() ? "]" : "\n  ]");
    }

    /**
     * Appends {@code text} as a JSON string. Only what JSON forbids unescaped is escaped: the quote, the
     * backslash and every character below {@code U+0020}; everything else, non-ASCII included, is written as
     * itself and carried by the UTF-8 encoding of the file.
     */
    private static StringBuilder string(StringBuilder json, String text) {
        json.append('"');
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            switch (character) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (character < 0x20) {
                        json.append(String.format("\\u%04x", (int) character));
                    } else {
                        json.append(character);
                    }
                }
            }
        }
        return json.append('"');
    }
}
