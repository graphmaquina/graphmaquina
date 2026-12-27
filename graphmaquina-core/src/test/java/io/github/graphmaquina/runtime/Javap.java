package io.github.graphmaquina.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.spi.ToolProvider;

/** What the JDK's javap prints of a compiled class, for the tests that read the bytecode of the library. */
final class Javap {

    private static final String TOOL = "javap";

    private Javap() { }

    /** What {@code javap -p} prints for the class of the binary {@code name} compiled under {@code classes}. */
    static String members(Path classes, String name) {
        return print(name, "-p", "-cp", classes.toString(), name);
    }

    /** The lines {@code javap -c -p} prints for the compiled {@code type}. */
    static List<String> code(Class<?> type) throws URISyntaxException {
        Path classes = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        return print(type.getName(), "-c", "-p", "-cp", classes.toString(), type.getName()).lines().toList();
    }

    private static String print(String name, String... arguments) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = ToolProvider.findFirst(TOOL).orElseThrow().run(new PrintWriter(out), new PrintWriter(err),
                arguments);
        assertEquals(0, code, TOOL + " " + name + ": " + err);
        return out.toString();
    }
}
