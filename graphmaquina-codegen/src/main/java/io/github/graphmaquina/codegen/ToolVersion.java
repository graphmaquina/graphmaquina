package io.github.graphmaquina.codegen;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RelativePath;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Properties;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * The version of a generator. {@link #current()} is the one of this generator, as the build stamped it into
 * {@code io/github/graphmaquina/codegen/version.properties}.
 *
 * <p>The compile manifest and every export index this tool writes carry that one; the inventories and the request do
 * not. Of what it reads back, only the export index a classpath entry publishes is compared with it: one written by
 * another version is refused, so a stale artifact is diagnosed instead of being interpreted with the wrong rules. The
 * manifests and inventories of its own work directory are read whatever tool version wrote them.</p>
 */
public record ToolVersion(@NonNull String value) {

    /** Where the build stamps the version, beside this class. */
    private static final RelativePath RESOURCE =
            RelativePath.of(PackageName.of(ToolVersion.class), Path.of("version.properties"));

    /**
     * The version of the running generator.
     *
     * @throws IllegalStateException if the resource is missing or carries no {@code version}, which means the
     *     tool was packaged without its own build stamp; a value that still holds the unexpanded
     *     {@code ${version}} placeholder, as resources the build never filtered do, carries no version either
     */
    public static ToolVersion current() {
        Properties properties = new Properties();
        try (InputStream resource = ToolVersion.class.getResourceAsStream(RESOURCE.fileName().value())) {
            if (resource == null) {
                throw incomplete(Flaw.MISSING);
            }
            properties.load(resource);
        } catch (IOException failure) {
            throw new UncheckedIOException("cannot read " + RESOURCE, failure);
        }
        String version = properties.getProperty("version");
        if (version == null || version.isBlank()) {
            throw incomplete(Flaw.UNVERSIONED);
        }
        if (version.contains("${")) {
            throw new IllegalStateException(describeResource()
                + " declares " + version + ", a placeholder its build never replaced, instead of a"
                + " version; this tool runs from resources that carry no build stamp");
        }
        return new ToolVersion(version);
    }

    /** What is wrong with the build stamp of an incomplete tool jar, printed as the refusal of that jar words it. */
    @RequiredArgsConstructor
    private enum Flaw {
        MISSING("is missing"),
        UNVERSIONED("declares no version");

        private final String description;

        @Override
        public String toString() {
            return description;
        }
    }

    private static IllegalStateException incomplete(Flaw flaw) {
        return new IllegalStateException(describeResource() + " " + flaw + "; this tool jar is incomplete");
    }

    private static String describeResource() {
        return "the StateGraph generator resource " + RESOURCE;
    }

    /** What a refusal says of a document that this version wrote and {@code reader}, another version, reads. */
    public String describeAsWriterFor(@NonNull ToolVersion reader) {
        return "written by tool version " + this + "; this tool is " + reader;
    }

    @Override
    public String toString() {
        return value;
    }
}
