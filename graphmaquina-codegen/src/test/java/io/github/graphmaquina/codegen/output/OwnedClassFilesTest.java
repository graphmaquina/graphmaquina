package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.name.BinaryName;
import io.github.graphmaquina.codegen.name.SimpleName;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /** The class of the unit {@link Fx#DOCS}. */
    private static final BinaryName UNIT = new BinaryName(Fx.DOCS.value());

    @TempDir
    Path directory;

    /**
     * A member class of a local class, and a local or anonymous class inside an anonymous or local one, reach the
     * unit only through the {@code EnclosingMethod} of another class file than their own, which is followed too.
     */
    @Test
    void attributesEveryBinaryOfAUnitThroughChainsOfLocalAndAnonymousClasses() throws IOException {
        TypeName manual = new TypeName("fx.Docs$Manual");
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(Fx.DOCS, """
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
        sources.put(manual, """
                package fx;
                final class Docs$Manual {
                    void local() {
                        class Helper {
                            class Member { }
                        }
                    }
                }
                """);
        Path classes = Folder.CLASSES.in(directory);
        SourceFiles.Compilation compilation =
                SourceFiles.compileStrict(SourceFiles.write(Folder.SRC.in(directory), sources), classes);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        Set<String> ofDocs = Set.of("Docs$1$1Local$1.class", "Docs$1$1Local.class", "Docs$1.class",
                "Docs$1Outer$Member$1.class", "Docs$1Outer$Member$Deep.class", "Docs$1Outer$Member.class",
                "Docs$1Outer.class", "Docs$Transition.class", "Docs.class");
        Set<String> ofManual =
                Set.of("Docs$Manual$1Helper$Member.class", "Docs$Manual$1Helper.class", "Docs$Manual.class");
        Set<String> all = new TreeSet<>(ofDocs);
        all.addAll(ofManual);
        assertEquals(all, names(classes.resolve("fx")));

        assertEquals(ofDocs, fileNames(OwnedClassFiles.enumerate(classes, Set.of(Fx.DOCS))));
        assertEquals(ofManual, fileNames(OwnedClassFiles.enumerate(classes, Set.of(manual))));
    }

    /**
     * Class files that javac would never write, whose {@code InnerClasses} and {@code EnclosingMethod} lead from
     * each one to the other and back, lead to no unit: the walk ends, and neither file is attributed.
     */
    @Test
    void attributesNoBinaryWhoseChainComesBackToAClassItAlreadyReached() throws IOException {
        Path classes = Folder.CLASSES.in(directory);
        BinaryName first = new BinaryName("fx.Docs$1");
        BinaryName second = new BinaryName("fx.Docs$2");
        write(first, Map.of(first, Optional.empty()), Optional.of(second));
        write(second, Map.of(second, Optional.of(first), first, Optional.empty()), Optional.empty());

        List<Path> owned = assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> OwnedClassFiles.enumerate(classes, Set.of(Fx.DOCS)));

        assertEquals(List.of(), owned);
    }

    /**
     * The class files of units that hold strings, numbers of every width, a lambda and more constants than one byte can
     * count are found all the same, in the order of their paths whatever order the directories list them in.
     */
    @Test
    void attributesTheBinariesOfLargeUnitsInTheOrderOfTheirPaths() throws IOException {
        List<SimpleName> nested =
                Stream.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J").map(SimpleName::new).toList();
        StringBuilder members = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            members.append("    static final int CONSTANT_").append(index).append(" = ").append(100_000 + index)
                    .append(";\n");
        }
        for (SimpleName name : nested) {
            members.append("    static final class ").append(name).append(" { }\n");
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
        TypeName alike = new TypeName("ax.Docs");
        Path classes = compile(Map.of(Fx.DOCS, unit.formatted(Fx.PACKAGE, members), alike,
                unit.formatted("ax", members)));

        List<Path> owned = OwnedClassFiles.enumerate(classes, Set.of(Fx.DOCS, alike));

        List<Path> expected = new ArrayList<>();
        for (TypeName unitType : List.of(alike, Fx.DOCS)) {
            Path unitFile = SourceFiles.classFile(classes, unitType);
            for (SimpleName name : nested) {
                expected.add(unitFile.resolveSibling("Docs$" + name + SourceFiles.CLASS_SUFFIX));
            }
            expected.add(unitFile);
        }
        assertEquals(expected, owned);
    }

    /**
     * Without the class file of a class on the way, a member class is still traced through its own entries, while a
     * member of a local class, whose method only the missing file names, is left alone.
     */
    @Test
    void tracesABinaryPastAMissingClassFileOnlyAsFarAsItsOwnEntriesLead() throws IOException {
        Path classes = compile(Map.of(Fx.DOCS, """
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

        List<Path> owned = OwnedClassFiles.enumerate(classes, Set.of(Fx.DOCS));

        assertEquals(new TreeSet<>(List.of("Docs$Transition$Deep.class", "Docs.class")), fileNames(owned));
    }

    /** The class file of a class on the way says where that class is declared even when the first one does not. */
    @Test
    void tracesABinaryThroughAnEntryThatOnlyTheClassFileOnTheWayHolds() throws IOException {
        BinaryName member = new BinaryName("fx.Docs$Member");
        BinaryName local = new BinaryName("fx.Docs$Member$1");
        Path localFile = write(local, Map.of(local, Optional.empty()), Optional.of(member));
        Path memberFile = write(member, Map.of(member, Optional.of(UNIT)), Optional.empty());

        assertEquals(List.of(localFile, memberFile),
                OwnedClassFiles.enumerate(Folder.CLASSES.in(directory), Set.of(Fx.DOCS)));
    }

    /**
     * A resource and a directory named after a unit are the application's, and neither is a class file, so reading
     * either would fail the build.
     */
    @Test
    void readsNeitherAResourceNorADirectoryNamedLikeABinaryOfAUnit() throws IOException {
        Path classes = compile(Map.of(Fx.DOCS, "package fx;\nfinal class Docs { }\n"));
        Files.writeString(classes.resolve("fx/Docs.properties"), "title=Docs\n");
        Files.writeString(classes.resolve("fx/Docs$notes.txt"), "kept\n");
        Files.createDirectory(classes.resolve("fx/Docs$data.class"));

        assertEquals(List.of(SourceFiles.classFile(classes, Fx.DOCS)),
                OwnedClassFiles.enumerate(classes, Set.of(Fx.DOCS)));
    }

    /**
     * What a write that was cut short leaves is reported as such, with the file a build has to delete, whether the
     * attribute it ends in is one this tool reads or, as in the file javac writes for a class with members, not.
     */
    @Test
    void namesAClassFileThatEndsInsideItsLastAttribute() throws IOException {
        byte[] whole = classFile(UNIT, Map.of(), Optional.empty());
        byte[] ofJavac = Files.readAllBytes(SourceFiles.classFile(compile(Map.of(Fx.DOCS,
                "package fx;\nfinal class Docs { static final class Nested { } }\n")), Fx.DOCS));

        for (byte[] bytes : List.of(whole, ofJavac)) {
            assertEquals("truncated class file: " + unit(bytes), refusal(Arrays.copyOf(bytes, bytes.length - 1)));
        }
    }

    /** An attribute that says it is shorter than the value it holds names the file too. */
    @Test
    void namesAClassFileWhoseAttributeIsShorterThanItsValue() throws IOException {
        byte[] whole = classFile(UNIT, Map.of(), Optional.empty());
        byte[] shorter = Arrays.copyOf(whole, whole.length - 1);
        shorter[whole.length - 3] = 1;

        assertEquals("truncated class file attribute in " + unit(shorter), refusal(shorter));
    }

    /** An index one past the last constant names no constant, whether a string or a class is asked for. */
    @Test
    void namesAClassFileThatRefersToAConstantItDoesNotHold() throws IOException {
        byte[] noSourceFile = classFile(UNIT, Map.of(), Optional.empty());
        int strings = constants(noSourceFile);
        putShort(noSourceFile, noSourceFile.length - 2, strings);
        byte[] noEnclosing = classFile(UNIT, Map.of(), Optional.of(Fx.OUTER.topLevelBinaryName()));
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
    private Path compile(Map<TypeName, String> sources) {
        Path classes = Folder.CLASSES.in(directory);
        SourceFiles.Compilation compilation =
                SourceFiles.compileStrict(SourceFiles.write(Folder.SRC.in(directory), sources), classes);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        return classes;
    }

    /** Writes {@code bytes} as the class file of the unit {@code fx.Docs}. */
    private Path unit(byte[] bytes) throws IOException {
        Path file = SourceFiles.classFile(Folder.CLASSES.in(directory), Fx.DOCS);
        Files.createDirectories(file.getParent());
        return Files.write(file, bytes);
    }

    /** What the enumeration of {@code fx.Docs} says when {@code bytes} are its class file. */
    private String refusal(byte[] bytes) throws IOException {
        unit(bytes);
        return assertThrows(IOException.class, () -> OwnedClassFiles.enumerate(Folder.CLASSES.in(directory),
                Set.of(Fx.DOCS))).getMessage();
    }

    /**
     * The bytes of a class file of {@code fx.Docs} that ends inside its first field, right after the length
     * {@code length} of the one attribute that field announces.
     */
    private static byte[] withFieldAttribute(int length) throws IOException {
        byte[] whole = classFile(UNIT, Map.of(), Optional.empty());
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

    /** Writes into the class output the class file {@link #classFile} describes, and returns where it stands. */
    private Path write(BinaryName thisClass, Map<BinaryName, Optional<BinaryName>> outerOf,
            Optional<BinaryName> enclosing) throws IOException {
        Path file = SourceFiles.classFile(Folder.CLASSES.in(directory), new TypeName(thisClass.value()));
        Files.createDirectories(file.getParent());
        return Files.write(file, classFile(thisClass, outerOf, enclosing));
    }

    /**
     * The bytes of a class file of the unit {@code fx.Docs} that declares {@code thisClass} and carries no member: its
     * {@code SourceFile} is the unit's, its {@code InnerClasses} map each class of {@code outerOf} to its outer class,
     * if it has one, and its {@code EnclosingMethod}, present when {@code enclosing} is, names that class.
     */
    private static byte[] classFile(BinaryName thisClass, Map<BinaryName, Optional<BinaryName>> outerOf,
            Optional<BinaryName> enclosing) throws IOException {
        Pool pool = new Pool();
        int self = pool.type(thisClass);
        int superClass = pool.type(new BinaryName("java.lang.Object"));
        ByteArrayOutputStream attributeBytes = new ByteArrayOutputStream();
        DataOutputStream attributes = new DataOutputStream(attributeBytes);
        int count = 1;
        writeSourceFile(attributes, pool);
        if (!outerOf.isEmpty()) {
            count++;
            writeInnerClasses(attributes, pool, outerOf);
        }
        if (enclosing.isPresent()) {
            count++;
            writeEnclosingMethod(attributes, pool, enclosing.get());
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

    /** The {@code SourceFile} attribute naming the source of the unit {@code fx.Docs}. */
    private static void writeSourceFile(DataOutputStream attributes, Pool pool) throws IOException {
        attributes.writeShort(pool.utf8("SourceFile"));
        attributes.writeInt(2);
        attributes.writeShort(pool.utf8("Docs.java"));
    }

    /**
     * The {@code InnerClasses} attribute: each class of {@code outerOf} with its outer class, if it has one, in the
     * order of their names.
     */
    private static void writeInnerClasses(DataOutputStream attributes, Pool pool,
            Map<BinaryName, Optional<BinaryName>> outerOf) throws IOException {
        attributes.writeShort(pool.utf8("InnerClasses"));
        attributes.writeInt(2 + 8 * outerOf.size());
        attributes.writeShort(outerOf.size());
        for (BinaryName inner : outerOf.keySet().stream().sorted(Comparator.comparing(BinaryName::value)).toList()) {
            Optional<BinaryName> outer = outerOf.get(inner);
            attributes.writeShort(pool.type(inner));
            attributes.writeShort(outer.isEmpty() ? 0 : pool.type(outer.get()));
            attributes.writeShort(0);
            attributes.writeShort(0);
        }
    }

    /** The {@code EnclosingMethod} attribute naming the class {@code enclosing}. */
    private static void writeEnclosingMethod(DataOutputStream attributes, Pool pool, BinaryName enclosing)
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
        private final Map<BinaryName, Integer> types = new HashMap<>();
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

        /** The class {@code type}, by its internal name, which has slashes for dots. */
        int type(BinaryName type) throws IOException {
            Integer known = types.get(type);
            if (known != null) {
                return known;
            }
            int name = utf8(type.value().replace('.', '/'));
            out.writeByte(7);
            out.writeShort(name);
            types.put(type, next);
            return next++;
        }
    }
}
