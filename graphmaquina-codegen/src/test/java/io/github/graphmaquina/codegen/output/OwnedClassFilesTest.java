package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.SourceFiles;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies which class files {@link OwnedClassFiles} attributes to an owned unit: on class files javac really wrote,
 * every binary of the unit, however deep the chain of member, local and anonymous classes that leads from it to the
 * unit, and none of a top-level class whose name merely starts like the unit's; on hand-built class files whose
 * chains lead back to a class they already reached, none. A class file it cannot read is reported by its name, and
 * anything beside the classes that is no class file of the unit is not read at all.
 */
class OwnedClassFilesTest {

    @TempDir
    Path directory;

    /**
     * A member class of a local class, and a local or anonymous class inside an anonymous or local one, reach the
     * unit only through the {@code EnclosingMethod} of another class file than their own, which is followed too.
     */
    @Test
    void attributesEveryBinaryOfAUnitThroughChainsOfLocalAndAnonymousClasses() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("fx.Docs", """
                package fx;
                final class Docs {
                    static final class Transition { }
                    void local() {
                        class Outer {
                            class Member {
                                class Deep { }
                                Object anonymous = new Object() { };
                            }
                        }
                    }
                    Runnable task = new Runnable() {
                        @Override
                        public void run() {
                            class Local {
                                Object anonymous = new Object() { };
                            }
                        }
                    };
                }
                """);
        sources.put("fx.Docs$Manual", """
                package fx;
                final class Docs$Manual {
                    void local() {
                        class Helper {
                            class Member { }
                        }
                    }
                }
                """);
        Path classes = directory.resolve("classes");
        SourceFiles.Compilation compilation =
                SourceFiles.compileStrict(SourceFiles.write(directory.resolve("src"), sources), classes);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertEquals(new TreeSet<>(List.of("Docs$1$1Local$1.class", "Docs$1$1Local.class", "Docs$1.class",
                "Docs$1Outer$Member$1.class", "Docs$1Outer$Member$Deep.class", "Docs$1Outer$Member.class",
                "Docs$1Outer.class", "Docs$Manual$1Helper$Member.class", "Docs$Manual$1Helper.class",
                "Docs$Manual.class", "Docs$Transition.class", "Docs.class")), names(classes.resolve("fx")));

        List<Path> owned = OwnedClassFiles.enumerate(classes, Set.of(new TypeName("fx.Docs")));

        assertEquals(new TreeSet<>(List.of("Docs$1$1Local$1.class", "Docs$1$1Local.class", "Docs$1.class",
                "Docs$1Outer$Member$1.class", "Docs$1Outer$Member$Deep.class", "Docs$1Outer$Member.class",
                "Docs$1Outer.class", "Docs$Transition.class", "Docs.class")), fileNames(owned));
        assertEquals(new TreeSet<>(List.of("Docs$Manual$1Helper$Member.class", "Docs$Manual$1Helper.class",
                "Docs$Manual.class")), fileNames(OwnedClassFiles.enumerate(classes,
                Set.of(new TypeName("fx.Docs$Manual")))));
    }

    /**
     * Class files that javac would never write, whose {@code InnerClasses} and {@code EnclosingMethod} lead from
     * each one to the other and back, lead to no unit: the walk ends, and neither file is attributed.
     */
    @Test
    void attributesNoBinaryWhoseChainComesBackToAClassItAlreadyReached() throws IOException {
        Path classes = directory.resolve("classes");
        Files.createDirectories(classes.resolve("fx"));
        Files.write(classes.resolve("fx/Docs$1.class"),
                classFile("fx/Docs$1", "Docs.java", Map.of("fx/Docs$1", ""), "fx/Docs$2"));
        Files.write(classes.resolve("fx/Docs$2.class"),
                classFile("fx/Docs$2", "Docs.java", Map.of("fx/Docs$2", "fx/Docs$1", "fx/Docs$1", ""), ""));

        List<Path> owned = assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> OwnedClassFiles.enumerate(classes, Set.of(new TypeName("fx.Docs"))));

        assertEquals(List.of(), owned);
    }

    /**
     * The class files of units that hold strings, numbers of every width, a lambda and more constants than one byte can
     * count are found all the same, in the order of their paths whatever order the directories list them in.
     */
    @Test
    void attributesTheBinariesOfLargeUnitsInTheOrderOfTheirPaths() throws IOException {
        StringBuilder members = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            members.append("    static final int CONSTANT_").append(index).append(" = ").append(100_000 + index)
                    .append(";\n");
        }
        for (String nested : List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J")) {
            members.append("    static final class ").append(nested).append(" { }\n");
        }
        String unit = """
                package %s;
                final class Docs {
                    static String text() { return "text"; }
                    static long wide() { return 123_456_789_012L; }
                    static double exact() { return 1.5; }
                    static float shorter() { return 2.5f; }
                    static Runnable task() { return () -> text(); }
                %s}
                """;
        Path classes = compile(Map.of("fx.Docs", unit.formatted("fx", members), "ax.Docs",
                unit.formatted("ax", members)));

        List<Path> owned = OwnedClassFiles.enumerate(classes, Set.of(new TypeName("fx.Docs"), new TypeName("ax.Docs")));

        List<Path> expected = new ArrayList<>();
        for (String packageName : List.of("ax", "fx")) {
            for (String name : List.of("Docs$A", "Docs$B", "Docs$C", "Docs$D", "Docs$E", "Docs$F", "Docs$G", "Docs$H",
                    "Docs$I", "Docs$J", "Docs")) {
                expected.add(classes.resolve(packageName).resolve(name + ".class"));
            }
        }
        assertEquals(expected, owned);
    }

    /**
     * Without the class file of a class on the way, a member class is still traced through its own entries, while a
     * member of a local class, whose method only the missing file names, is left alone.
     */
    @Test
    void tracesABinaryPastAMissingClassFileOnlyAsFarAsItsOwnEntriesLead() throws IOException {
        Path classes = compile(Map.of("fx.Docs", """
                package fx;
                final class Docs {
                    static final class Transition {
                        static final class Deep { }
                    }
                    void local() {
                        class Outer {
                            class Member { }
                        }
                    }
                }
                """));
        Files.delete(classes.resolve("fx/Docs$Transition.class"));
        Files.delete(classes.resolve("fx/Docs$1Outer.class"));

        List<Path> owned = OwnedClassFiles.enumerate(classes, Set.of(new TypeName("fx.Docs")));

        assertEquals(new TreeSet<>(List.of("Docs$Transition$Deep.class", "Docs.class")), fileNames(owned));
    }

    /** The class file of a class on the way says where that class is declared even when the first one does not. */
    @Test
    void tracesABinaryThroughAnEntryThatOnlyTheClassFileOnTheWayHolds() throws IOException {
        Path classes = directory.resolve("classes");
        Files.createDirectories(classes.resolve("fx"));
        Path local = Files.write(classes.resolve("fx/Docs$Member$1.class"), classFile("fx/Docs$Member$1", "Docs.java",
                Map.of("fx/Docs$Member$1", ""), "fx/Docs$Member"));
        Path member = Files.write(classes.resolve("fx/Docs$Member.class"),
                classFile("fx/Docs$Member", "Docs.java", Map.of("fx/Docs$Member", "fx/Docs"), ""));

        assertEquals(List.of(local, member), OwnedClassFiles.enumerate(classes, Set.of(new TypeName("fx.Docs"))));
    }

    /**
     * A resource and a directory named after a unit are the application's, and neither is a class file, so reading
     * either would fail the build.
     */
    @Test
    void readsNeitherAResourceNorADirectoryNamedLikeABinaryOfAUnit() throws IOException {
        Path classes = compile(Map.of("fx.Docs", "package fx;\nfinal class Docs { }\n"));
        Files.writeString(classes.resolve("fx/Docs.properties"), "title=Docs\n");
        Files.writeString(classes.resolve("fx/Docs$notes.txt"), "kept\n");
        Files.createDirectory(classes.resolve("fx/Docs$data.class"));

        assertEquals(List.of(classes.resolve("fx/Docs.class")),
                OwnedClassFiles.enumerate(classes, Set.of(new TypeName("fx.Docs"))));
    }

    /**
     * What a write that was cut short leaves is reported as such, with the file a build has to delete, whether the
     * attribute it ends in is one this tool reads or, as in the file javac writes for a class with members, not.
     */
    @Test
    void namesAClassFileThatEndsInsideItsLastAttribute() throws IOException {
        byte[] whole = classFile("fx/Docs", "Docs.java", Map.of(), "");
        byte[] ofJavac = Files.readAllBytes(compile(Map.of("fx.Docs",
                "package fx;\nfinal class Docs { static final class Nested { } }\n")).resolve("fx/Docs.class"));

        for (byte[] bytes : List.of(whole, ofJavac)) {
            assertEquals("truncated class file: " + unit(bytes), refusal(Arrays.copyOf(bytes, bytes.length - 1)));
        }
    }

    /** An attribute that says it is shorter than the value it holds names the file too. */
    @Test
    void namesAClassFileWhoseAttributeIsShorterThanItsValue() throws IOException {
        byte[] whole = classFile("fx/Docs", "Docs.java", Map.of(), "");
        byte[] shorter = Arrays.copyOf(whole, whole.length - 1);
        shorter[whole.length - 3] = 1;

        assertEquals("truncated class file attribute in " + unit(shorter), refusal(shorter));
    }

    /** An index one past the last constant names no constant, whether a string or a class is asked for. */
    @Test
    void namesAClassFileThatRefersToAConstantItDoesNotHold() throws IOException {
        byte[] noSourceFile = classFile("fx/Docs", "Docs.java", Map.of(), "");
        int strings = constants(noSourceFile);
        putShort(noSourceFile, noSourceFile.length - 2, strings);
        byte[] noEnclosing = classFile("fx/Docs", "Docs.java", Map.of(), "fx/Outer");
        int classes = constants(noEnclosing);
        putShort(noEnclosing, noEnclosing.length - 4, classes);

        assertEquals("constant pool entry " + strings + " is not a string in " + unit(noSourceFile),
                refusal(noSourceFile));
        assertEquals("constant pool entry " + classes + " is not a class in " + unit(noEnclosing),
                refusal(noEnclosing));
    }

    /**
     * An attribute of a member may claim as many bytes as an array of this JVM can hold, so a file that ends before
     * them is a truncated one, while one byte more is a length no class file this tool reads can have.
     */
    @Test
    void tellsATruncatedMemberAttributeFromOneOfALengthItCannotRead() throws IOException {
        byte[] longest = withFieldAttribute(Integer.MAX_VALUE);
        byte[] longer = withFieldAttribute(Integer.MIN_VALUE);

        assertEquals("truncated class file: " + unit(longest), refusal(longest));
        assertEquals("class file attribute of 2147483648 bytes in " + unit(longer), refusal(longer));
    }

    /** Compiles {@code sources} into a class output of the test directory and returns that output. */
    private Path compile(Map<String, String> sources) {
        Path classes = directory.resolve("classes");
        SourceFiles.Compilation compilation =
                SourceFiles.compileStrict(SourceFiles.write(directory.resolve("src"), sources), classes);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        return classes;
    }

    /** Writes {@code bytes} as the class file of the unit {@code fx.Docs}. */
    private Path unit(byte[] bytes) throws IOException {
        Path file = directory.resolve("classes/fx/Docs.class");
        Files.createDirectories(file.getParent());
        return Files.write(file, bytes);
    }

    /** What the enumeration of {@code fx.Docs} says when {@code bytes} are its class file. */
    private String refusal(byte[] bytes) throws IOException {
        unit(bytes);
        return assertThrows(IOException.class, () -> OwnedClassFiles.enumerate(directory.resolve("classes"),
                Set.of(new TypeName("fx.Docs")))).getMessage();
    }

    /**
     * The bytes of a class file of {@code fx.Docs} that ends inside its first field, right after the length
     * {@code length} of the one attribute that field announces.
     */
    private static byte[] withFieldAttribute(int length) throws IOException {
        byte[] whole = classFile("fx/Docs", "Docs.java", Map.of(), "");
        // What follows the interfaces: no field, no method, one attribute, its name, its length and its value.
        int fields = whole.length - 14;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(whole, 0, fields);
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(1);
        out.writeShort(0);
        out.writeShort(1);
        out.writeShort(1);
        out.writeShort(1);
        out.writeShort(1);
        out.writeInt(length);
        return bytes.toByteArray();
    }

    /** The number of constants {@code classFile} announces, one more than the index of its last one. */
    private static int constants(byte[] classFile) {
        return ((classFile[8] & 0xFF) << 8) | (classFile[9] & 0xFF);
    }

    private static void putShort(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value >> 8);
        bytes[offset + 1] = (byte) value;
    }

    private static Set<String> names(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return fileNames(files.toList());
        }
    }

    private static Set<String> fileNames(List<Path> files) {
        Set<String> names = new TreeSet<>();
        for (Path file : files) {
            names.add(file.getFileName().toString());
        }
        return names;
    }

    /**
     * The bytes of a class file that declares {@code thisClass} and carries no member: its {@code SourceFile} is
     * {@code sourceFile}, its {@code InnerClasses} map each class of {@code outerOf} to its outer class, none for an
     * empty one, and its {@code EnclosingMethod}, present when {@code enclosing} is not empty, names that class.
     * Class names are internal ones, with slashes.
     */
    private static byte[] classFile(String thisClass, String sourceFile, Map<String, String> outerOf,
            String enclosing) throws IOException {
        Pool pool = new Pool();
        int self = pool.type(thisClass);
        int superClass = pool.type("java/lang/Object");
        ByteArrayOutputStream attributeBytes = new ByteArrayOutputStream();
        DataOutputStream attributes = new DataOutputStream(attributeBytes);
        int count = 1;
        writeSourceFile(attributes, pool, sourceFile);
        if (!outerOf.isEmpty()) {
            count++;
            writeInnerClasses(attributes, pool, outerOf);
        }
        if (!enclosing.isEmpty()) {
            count++;
            writeEnclosingMethod(attributes, pool, enclosing);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0xCAFEBABE);
        out.writeShort(0);
        out.writeShort(65);
        out.writeShort(pool.next);
        pool.entries.writeTo(out);
        out.writeShort(0x0020);
        out.writeShort(self);
        out.writeShort(superClass);
        out.writeShort(0);
        out.writeShort(0);
        out.writeShort(0);
        out.writeShort(count);
        attributeBytes.writeTo(out);
        return bytes.toByteArray();
    }

    /** The {@code SourceFile} attribute naming {@code sourceFile}. */
    private static void writeSourceFile(DataOutputStream attributes, Pool pool, String sourceFile)
            throws IOException {
        attributes.writeShort(pool.utf8("SourceFile"));
        attributes.writeInt(2);
        attributes.writeShort(pool.utf8(sourceFile));
    }

    /**
     * The {@code InnerClasses} attribute: each class of {@code outerOf} with its outer class, or with none for an
     * entry whose outer class is empty.
     */
    private static void writeInnerClasses(DataOutputStream attributes, Pool pool, Map<String, String> outerOf)
            throws IOException {
        attributes.writeShort(pool.utf8("InnerClasses"));
        attributes.writeInt(2 + 8 * outerOf.size());
        attributes.writeShort(outerOf.size());
        for (Map.Entry<String, String> entry : new TreeMap<>(outerOf).entrySet()) {
            attributes.writeShort(pool.type(entry.getKey()));
            attributes.writeShort(entry.getValue().isEmpty() ? 0 : pool.type(entry.getValue()));
            attributes.writeShort(0);
            attributes.writeShort(0);
        }
    }

    /** The {@code EnclosingMethod} attribute naming the class {@code enclosing}. */
    private static void writeEnclosingMethod(DataOutputStream attributes, Pool pool, String enclosing)
            throws IOException {
        attributes.writeShort(pool.utf8("EnclosingMethod"));
        attributes.writeInt(4);
        attributes.writeShort(pool.type(enclosing));
        attributes.writeShort(0);
    }

    /** The constant pool of a class file being written: each string and each class entered once. */
    private static final class Pool {

        private final ByteArrayOutputStream entries = new ByteArrayOutputStream();
        private final DataOutputStream out = new DataOutputStream(entries);
        private final Map<String, Integer> strings = new HashMap<>();
        private final Map<String, Integer> types = new HashMap<>();
        private int next = 1;

        int utf8(String value) throws IOException {
            Integer known = strings.get(value);
            if (known != null) {
                return known;
            }
            out.writeByte(1);
            out.writeUTF(value);
            strings.put(value, next);
            return next++;
        }

        int type(String internalName) throws IOException {
            Integer known = types.get(internalName);
            if (known != null) {
                return known;
            }
            int name = utf8(internalName);
            out.writeByte(7);
            out.writeShort(name);
            types.put(internalName, next);
            return next++;
        }
    }
}
