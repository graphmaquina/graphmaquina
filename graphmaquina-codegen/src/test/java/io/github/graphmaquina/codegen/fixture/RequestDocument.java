package io.github.graphmaquina.codegen.fixture;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.source.SourceFiles;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * A generation request as a build plugin writes it: a JSON document, whose member names are written out here because
 * they are what a plugin and the tool agree on. It asks for the sources under {@link Folder#ORIGINALS}, over the
 * classpath of the test JVM, and names neither a release nor an encoding until a test adds one.
 */
public final class RequestDocument {

    private final Path project;
    private final JsonObject members = new JsonObject();

    public RequestDocument(Path project, CompilationId compilation) {
        this.project = project;
        members.addProperty("projectDirectory", project.toString());
        members.add("sources", texts(List.of(Folder.ORIGINALS.in(project))));
        members.add("classpath", texts(SourceFiles.classpath()));
        members.addProperty("sourcesOutput", Folder.GENERATED.in(project).toString());
        members.addProperty("processorSourcesOutput", Folder.PROCESSOR.in(project).toString());
        members.addProperty("classesOutput", Folder.CLASSES.in(project).toString());
        members.addProperty("workDirectory", Folder.WORK.in(project).toString());
        members.addProperty("compilationId", compilation.value());
    }

    /** Adds the release the sources are written for. */
    public RequestDocument release(int release) {
        members.addProperty("release", release);
        return this;
    }

    /** Adds the encoding the sources are kept in. */
    public RequestDocument encoding(Charset encoding) {
        members.addProperty("encoding", encoding.name());
        return this;
    }

    /** Writes this document into the project and reads it back the way the command line reads it. */
    public GenerationRequest read() throws IOException {
        Path file = RequestFile.GENERATION.in(project);
        Files.writeString(file, new Gson().toJson(members), StandardCharsets.UTF_8);
        return ManifestCodec.readRequest(file);
    }

    private static JsonArray texts(List<Path> paths) {
        JsonArray array = new JsonArray();
        for (Path path : paths) {
            array.add(path.toString());
        }
        return array;
    }
}
