package io.github.graphmaquina.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;

/** What the JDK's javap prints of a compiled class, for the tests that read the bytecode of the library. */
final class Javap {

    /** An instruction in the lines of {@link #code}: its offset, its mnemonic and its operands. */
    static final Pattern INSTRUCTION = Pattern.compile("\\s+(\\d+): ([a-z][a-z0-9_]*)\\s*(.*)");

    private static final Pattern CALL_OR_ALLOCATION = Pattern.compile("(invoke\\S*|new|\\S*newarray)( .*)?");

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

    /**
     * Whether {@code instructionText}, a mnemonic and what follows it, calls a method or allocates, where a
     * StackOverflowError or an OutOfMemoryError can strike.
     */
    static boolean callsOrAllocates(String instructionText) {
        return CALL_OR_ALLOCATION.matcher(instructionText).matches();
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
