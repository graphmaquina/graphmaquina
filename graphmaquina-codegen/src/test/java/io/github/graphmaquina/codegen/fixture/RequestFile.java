package io.github.graphmaquina.codegen.fixture;

import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The files a test writes a request to. The tool is given their path and knows no name of them. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum RequestFile {

    GENERATION("request.json"),
    EXPORT("export-request.json"),
    LIST_EXPORTS("list-exports-request.json");

    private final String text;

    /** This file in {@code directory}, which may not hold it yet. */
    public Path in(Path directory) {
        return directory.resolve(text);
    }
}
