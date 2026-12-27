package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.internal.GoldenResource;
import io.github.graphmaquina.test.internal.GoldenStore;
import io.github.graphmaquina.test.snapshot.GoldenOptions;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

/**
 * Contract of the golden store and of its configuration. Reading resolves the resource through the class
 * loader and never writes; update resolves the file through the source root and never reads the class path,
 * so a stale build output cannot make a matching source be rewritten. Names that could steer a write out of
 * the root — absolute, backslashed, drive-prefixed, with an empty or relative segment, or reaching outside
 * through a symbolic link — are refused before any file is touched, and the failure of a comparison carries
 * the rendered difference, not both documents.
 */
class GoldenStoreTest {

    private static final GoldenStore.Difference DIFF =
            (expected, actual) -> "<" + expected + "|" + actual + ">";

    /** What a golden holds when any text will do, and a text that differs from it. */
    private static final String CONTENT = "a\n";
    private static final String OTHER_CONTENT = "b\n";

    /** Two texts that share their first line, and what {@link #DIFF} answers for them. */
    private static final String LINES = "a\nb\n";
    private static final String CHANGED_LINES = "a\nc\n";
    private static final String CHANGED_DIFF = "<a\nb\n|a\nc\n>";

    private static final String UNICODE = "é ☃ \uD83D\uDE80\n";

    /** What a linked file holds before an update and after it. */
    private static final String OLD = "old\n";
    private static final String NEW = "new\n";

    /** Targets of the links the tests make, relative to the directory of the link. */
    private static final Path LINK_TO_SHARED = Path.of("../shared/x.dot");
    private static final Path LINK_TO_NESTED = Path.of("shared/nested/x.dot");

    private static final String LINK_SURVIVES = "the link must survive the update";

    // --- the premise of this task: read, fail with a diff, and update --------------------------------

    @Test
    void aMatchingResourcePasses(@TempDir Path root) throws Exception {
        Files.createDirectories(Folder.GOLDEN.in(root));
        Files.writeString(Golden.GOLDEN_X.in(root), LINES, StandardCharsets.UTF_8);
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), LINES,
                    GoldenOptions.readOnly(loader), DIFF);
        }
    }

    @Test
    void aDifferingResourceFailsWithTheRenderedDifference(@TempDir Path root) throws Exception {
        Files.createDirectories(Folder.GOLDEN.in(root));
        Files.writeString(Golden.GOLDEN_X.in(root), LINES, StandardCharsets.UTF_8);
        try (URLClassLoader loader = loader(root)) {
            GraphAssertionError error = assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), CHANGED_LINES,
                            GoldenOptions.readOnly(loader), DIFF));
            assertEquals(Golden.GOLDEN_X.path(), error.context().value());
            assertEquals(Property.CONTENT.text(), error.property().label());
            assertEquals(Reported.MATCHING_GOLDEN, error.expected());
            assertEquals(CHANGED_DIFF, error.actual());
            assertEquals("golden/x.dot: content expected <matching golden> but was <<a\nb\n|a\nc\n>>"
                    + Reported.REGENERATE, error.getMessage());
        }
    }

    @Test
    void aMissingResourceExplainsHowToTurnOnUpdate(@TempDir Path root) throws Exception {
        try (URLClassLoader loader = loader(root)) {
            GraphAssertionError error = assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.GOLDEN_ABSENT.resource(), CONTENT,
                            GoldenOptions.readOnly(loader), DIFF));
            assertEquals(Golden.GOLDEN_ABSENT.path(), error.context().value());
            assertEquals(Property.CONTENT.text(), error.property().label());
            assertEquals(Reported.EXISTING_GOLDEN, error.expected());
            assertTrue(String.valueOf(error.actual()).contains("-D" + GoldenOptions.UPDATE_PROPERTY + "=true"),
                    String.valueOf(error.actual()));
            assertTrue(String.valueOf(error.actual()).contains("-D" + GoldenOptions.ROOT_PROPERTY + "="),
                    String.valueOf(error.actual()));
        }
    }

    /**
     * A class-path directory answers a stream of its own entry names, which the comparison would otherwise
     * take for the golden and report as a content difference.
     */
    @Test
    void aResourceThatNamesADirectoryIsNotAGolden(@TempDir Path root) throws Exception {
        Files.createDirectories(root.resolve("golden/sub"));
        Files.writeString(root.resolve("golden/a.dot"), "digraph {}\n", StandardCharsets.UTF_8);
        try (URLClassLoader loader = loader(root)) {
            GraphAssertionError error = assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(new GoldenResource(Folder.GOLDEN.path()), "digraph {}\n",
                            GoldenOptions.readOnly(loader), DIFF));
            assertEquals(Folder.GOLDEN.path(), error.context().value());
            assertEquals(Property.CONTENT.text(), error.property().label());
            assertEquals(Reported.EXISTING_GOLDEN, error.expected());
            assertEquals("a directory", error.actual());
            assertEquals("golden: content expected <an existing golden resource> but was <a directory>",
                    error.getMessage());
        }
    }

    // --- what counts as equal -----------------------------------------------------------------------

    @Test
    void lineTerminatorsAreNormalizedOnBothSides(@TempDir Path root) throws Exception {
        Files.writeString(Golden.X.in(root), "a\r\nb\r\n", StandardCharsets.UTF_8);
        try (URLClassLoader loader = loader(root)) {
            GoldenOptions options = GoldenOptions.readOnly(loader);
            GoldenStore.assertMatches(Golden.X.resource(), LINES, options, DIFF);
            GoldenStore.assertMatches(Golden.X.resource(), "a\rb\r", options, DIFF);
        }
    }

    /** An editor may save a UTF-8 golden with a byte order mark; the mark is no part of the text it holds. */
    @Test
    void aByteOrderMarkIsNotPartOfTheGolden(@TempDir Path root) throws Exception {
        Files.writeString(Golden.X.in(root), "\uFEFFa\nb\n", StandardCharsets.UTF_8);
        try (URLClassLoader loader = loader(root)) {
            GoldenOptions options = GoldenOptions.readOnly(loader);
            GoldenStore.assertMatches(Golden.X.resource(), LINES, options, DIFF);
            GraphAssertionError error = assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.X.resource(), CHANGED_LINES, options, DIFF));
            assertEquals(CHANGED_DIFF, error.actual());
        }
    }

    @Test
    void blanksInsideALineAreCompared(@TempDir Path root) throws Exception {
        Files.writeString(Golden.X.in(root), "a \n", StandardCharsets.UTF_8);
        try (URLClassLoader loader = loader(root)) {
            GraphAssertionError error = assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.X.resource(), CONTENT,
                            GoldenOptions.readOnly(loader), DIFF));
            assertEquals("<a \n|a\n>", error.actual());
        }
    }

    @Test
    void unicodeSurvivesAWriteAndTheReadThatFollows(@TempDir Path root) throws Exception {
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), UNICODE,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            assertEquals(List.of(Golden.GOLDEN_X.in(root)), written);
            assertEquals(UNICODE,
                    Files.readString(Golden.GOLDEN_X.in(root), StandardCharsets.UTF_8));
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), UNICODE,
                    GoldenOptions.readOnly(loader), DIFF);
        }
    }

    /** A text may hold no ASCII character at all, not even a line feed, and is UTF-8 like any other. */
    @Test
    void aGoldenWithoutOneAsciiCharacterIsReadAsUtf8(@TempDir Path root) throws Exception {
        Files.writeString(Golden.X.in(root), "\u00e9\u2603", StandardCharsets.UTF_8);
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.X.resource(), "\u00e9\u2603",
                    GoldenOptions.readOnly(loader), DIFF);
        }
    }

    @Test
    void aResourceThatIsNotUtf8NamesTheResourceAndKeepsTheCause(@TempDir Path root) throws Exception {
        Files.write(Golden.X.in(root), new byte[] {(byte) 0xC3, (byte) 0x28, (byte) 0x0A});
        try (URLClassLoader loader = loader(root)) {
            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> GoldenStore.assertMatches(Golden.X.resource(), CONTENT,
                            GoldenOptions.readOnly(loader), DIFF));
            assertTrue(error.getMessage().contains("<x.dot>"), error.getMessage());
            assertTrue(error.getMessage().contains("UTF-8"), error.getMessage());
            assertInstanceOf(CharacterCodingException.class, error.getCause());
        }
    }

    // --- update mode --------------------------------------------------------------------------------

    @Test
    void updateCreatesTheMissingDirectoriesAndReportsOnce(@TempDir Path root) throws Exception {
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenOptions options = GoldenOptions.updating(loader, root, written::add);
            GoldenStore.assertMatches(Golden.DEEP_X.resource(), CONTENT, options, DIFF);
            assertEquals(List.of(Golden.DEEP_X.in(root)), written);
            assertEquals(CONTENT, Files.readString(Golden.DEEP_X.in(root), StandardCharsets.UTF_8));
            GoldenStore.assertMatches(Golden.DEEP_X.resource(), CONTENT, options, DIFF);
            assertEquals(1, written.size());
            try (Stream<Path> leftovers = Files.list(root.resolve("deep/nested"))) {
                assertEquals(List.of(Golden.DEEP_X.in(root)), leftovers.toList());
            }
        }
    }

    @Test
    void updateRewritesADifferingSourceAndReportsEveryWrite(@TempDir Path root) throws Exception {
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenOptions options = GoldenOptions.updating(loader, root, written::add);
            GoldenStore.assertMatches(Golden.X.resource(), CONTENT, options, DIFF);
            GoldenStore.assertMatches(Golden.X.resource(), OTHER_CONTENT, options, DIFF);
            assertEquals(List.of(Golden.X.in(root), Golden.X.in(root)), written);
            assertEquals(OTHER_CONTENT, Files.readString(Golden.X.in(root), StandardCharsets.UTF_8));
        }
    }

    @Test
    void updateComparesTheSourceFileAndNotTheClassPath(@TempDir Path root) throws Exception {
        Files.writeString(Golden.X.in(root), CONTENT, StandardCharsets.UTF_8);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader stale = new URLClassLoader(new URL[0], null)) {
            GoldenStore.assertMatches(Golden.X.resource(), CONTENT,
                    GoldenOptions.updating(stale, root, written::add), DIFF);
            assertEquals(List.of(), written);
            assertEquals(CONTENT, Files.readString(Golden.X.in(root), StandardCharsets.UTF_8));
        }
    }

    /**
     * Update mode is the one path meant to repair a golden, so a source file that cannot be decoded — saved as
     * Latin-1, say — is replaced like any other differing one. Only a read refuses it.
     */
    @Test
    void updateReplacesASourceThatIsNotUtf8(@TempDir Path root) throws Exception {
        Files.write(Golden.X.in(root), "caf\u00e9\n".getBytes(StandardCharsets.ISO_8859_1));
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.X.resource(), CONTENT,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            assertEquals(List.of(Golden.X.in(root)), written);
            assertEquals(CONTENT, Files.readString(Golden.X.in(root), StandardCharsets.UTF_8));
            GoldenStore.assertMatches(Golden.X.resource(), CONTENT, GoldenOptions.readOnly(loader), DIFF);
        }
    }

    @Test
    void updateWritesUnderARootWithSpacesAndNeverBesideTheWorkingDirectory(@TempDir Path root)
            throws Exception {
        Path spaced = Files.createDirectories(root.resolve("a b"));
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), CONTENT,
                    GoldenOptions.updating(loader, spaced, written::add), DIFF);
            assertEquals(List.of(Golden.GOLDEN_X.in(spaced)), written);
            assertEquals(CONTENT, Files.readString(Golden.GOLDEN_X.in(spaced), StandardCharsets.UTF_8));
            assertFalse(Files.exists(Path.of(Golden.GOLDEN_X.path())));
        }
    }

    @Test
    void aResourceInsideAJarIsReadLikeAnyOther(@TempDir Path root) throws Exception {
        Path archive = root.resolve("goldens.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(archive))) {
            jar.putNextEntry(new JarEntry(Golden.GOLDEN_X.path()));
            jar.write(LINES.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        try (URLClassLoader loader = new URLClassLoader(new URL[] {archive.toUri().toURL()}, null)) {
            GoldenOptions options = GoldenOptions.readOnly(loader);
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), LINES, options, DIFF);
            assertEquals(CHANGED_DIFF, assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), CHANGED_LINES,
                            options, DIFF)).actual());
        }
    }

    @Test
    void aSourceRootThatIsNotADirectoryIsRefused(@TempDir Path root) throws Exception {
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> GoldenStore.assertMatches(Golden.X.resource(), CONTENT,
                            GoldenOptions.updating(loader, root.resolve("absent"), written::add), DIFF));
            assertTrue(error.getMessage().contains("is not a directory"), error.getMessage());
        }
        assertEquals(List.of(), written);
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void readModeWritesNothingAtAll(@TempDir Path root) {
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.update(false);
            properties.root(root);
            GoldenOptions options = GoldenOptions.defaults();
            assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.NEVER_WRITTEN.resource(), CONTENT,
                            options, DIFF));
            try (Stream<Path> entries = Files.list(root)) {
                assertEquals(List.of(), entries.toList());
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        }
    }

    /**
     * A golden is a source file the build rewrites, so it must end up with the permissions a newly written
     * file gets — not the owner-only ones a temporary file is created with and a move would preserve.
     */
    @Test
    void aWrittenGoldenCarriesThePermissionsOfANewlyWrittenFile(@TempDir Path root) throws Exception {
        assumeTrue(Files.getFileAttributeView(root, PosixFileAttributeView.class) != null,
                "the file system carries no POSIX permissions");
        Files.writeString(root.resolve("reference.dot"), CONTENT, StandardCharsets.UTF_8);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), CONTENT,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
        }
        assertEquals(List.of(Golden.GOLDEN_X.in(root)), written);
        assertEquals(Files.getPosixFilePermissions(root.resolve("reference.dot")),
                Files.getPosixFilePermissions(Golden.GOLDEN_X.in(root)));
    }

    // --- names that must never reach the file system ------------------------------------------------

    @Test
    void aNameThatCouldLeaveTheRootIsRejected() {
        for (String resource : List.of("", "/golden/x.dot", "golden\\x.dot", "golden//x.dot",
                "golden/./x.dot", "golden/../../x.dot", "C:/golden/x.dot", "golden/", "..",
                "golden/" + (char) 0 + "x.dot")) {
            assertThrows(IllegalArgumentException.class,
                    () -> GoldenStore.assertMatches(new GoldenResource(resource), CONTENT,
                            GoldenOptions.readOnly(GoldenStoreTest.class.getClassLoader()), DIFF),
                    "<" + resource + "> was accepted");
        }
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> GoldenStore.assertMatches(new GoldenResource("golden/../../x.dot"), CONTENT,
                        GoldenOptions.readOnly(GoldenStoreTest.class.getClassLoader()), DIFF))
                .getMessage().contains("relative segment"));
    }

    /** A separator or a NUL is refused in the first place of a name too, and so is a drive prefix on its own. */
    @Test
    void aNameThatStartsWithAForbiddenCharacterOrIsADriveAloneIsRejected() {
        GoldenOptions options = GoldenOptions.readOnly(GoldenStoreTest.class.getClassLoader());
        for (String resource : List.of("\\x.dot", (char) 0 + "x.dot")) {
            assertEquals("the resource <" + resource + "> must use / as its only separator and carry no NUL",
                    assertThrows(IllegalArgumentException.class,
                            () -> GoldenStore.assertMatches(new GoldenResource(resource), CONTENT,
                                    options, DIFF)).getMessage());
        }
        assertEquals("the resource <C:> carries a drive prefix", assertThrows(IllegalArgumentException.class,
                () -> GoldenStore.assertMatches(new GoldenResource("C:"), CONTENT, options, DIFF)).getMessage());
    }

    /** Only an empty segment, {@code .} and {@code ..} are relative: other names with dots are plain ones. */
    @Test
    void aNameWithOtherDotsIsAccepted() {
        for (String resource : List.of("x", "golden/...", ".hidden/x.dot", "..golden/x..dot", "golden/x.",
                "CC:/x.dot")) {
            assertEquals(resource, new GoldenResource(resource).toString());
        }
    }

    @Test
    void aSymbolicLinkOutOfTheRootIsRejected(@TempDir Path root, @TempDir Path outside) throws Exception {
        Files.createSymbolicLink(Folder.AWAY.in(root), outside);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            for (Golden golden : List.of(Golden.AWAY_X, Golden.AWAY_MISSING_X)) {
                IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                        () -> GoldenStore.assertMatches(golden.resource(), CONTENT,
                                GoldenOptions.updating(loader, root, written::add), DIFF));
                assertTrue(error.getMessage().contains("outside the source root"), error.getMessage());
            }
        }
        assertEquals(List.of(), written);
        try (Stream<Path> entries = Files.list(outside)) {
            assertEquals(List.of(), entries.toList());
        }
    }

    @Test
    void anEscapingParentIsRejectedEvenWhenItsTargetReturnsInsideAndMatches(@TempDir Path temp)
            throws Exception {
        Path root = Files.createDirectory(Folder.ROOT.in(temp));
        Path outside = Files.createDirectory(Folder.OUTSIDE.in(temp));
        Path inside = Files.writeString(root.resolve("inside.dot"), OLD);
        Files.createSymbolicLink(Folder.AWAY.in(root), outside);
        Path external = Files.createSymbolicLink(Golden.X.in(outside), inside);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            assertThrows(IllegalArgumentException.class,
                    () -> GoldenStore.assertMatches(Golden.AWAY_X.resource(), OLD,
                            GoldenOptions.updating(loader, root, written::add), DIFF));
        }
        assertTrue(Files.isSymbolicLink(external));
        assertEquals(inside, Files.readSymbolicLink(external));
        assertEquals(OLD, Files.readString(inside));
        assertEquals(List.of(), written);
        try (Stream<Path> entries = Files.list(outside)) {
            assertEquals(List.of(external), entries.toList());
        }
    }

    @Test
    void aSymbolicLinkThatStaysInsideAllowsNestedUpdates(@TempDir Path root) throws Exception {
        Path inside = Files.createDirectory(Folder.INSIDE.in(root));
        Path alias = Files.createSymbolicLink(Folder.ALIAS.in(root), inside);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenOptions update = GoldenOptions.updating(loader, root, written::add);
            GoldenStore.assertMatches(Golden.ALIAS_X.resource(), NEW, update, DIFF);
            GoldenStore.assertMatches(Golden.ALIAS_X.resource(), NEW, update, DIFF);
            GoldenStore.assertMatches(Golden.ALIAS_X.resource(), NEW,
                    GoldenOptions.readOnly(loader), DIFF);
        }
        assertTrue(Files.isSymbolicLink(alias));
        assertEquals(NEW, Files.readString(inside.resolve("nested/x.dot")));
        assertEquals(List.of(Golden.ALIAS_X.in(root)), written);
        try (Stream<Path> entries = Files.list(inside.resolve("nested"))) {
            assertEquals(List.of(inside.resolve("nested/x.dot")), entries.toList());
        }
    }

    /**
     * The store accepts a link that stays inside the root, so an update has to write through a link that is
     * the golden itself: replacing it would leave the shared file stale and the golden a copy of its own.
     */
    @Test
    void aSymbolicLinkToAFileInsideTheRootIsWrittenThroughAndKept(@TempDir Path root) throws Exception {
        Path shared = Files.createDirectory(Folder.SHARED.in(root));
        Path module = Files.createDirectory(Folder.MODULE.in(root));
        Path target = Files.writeString(Golden.X.in(shared), OLD);
        Path link = Files.createSymbolicLink(Golden.X.in(module), LINK_TO_SHARED);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.readOnly(loader), DIFF);
        }
        assertTrue(Files.isSymbolicLink(link), LINK_SURVIVES);
        assertEquals(LINK_TO_SHARED, Files.readSymbolicLink(link));
        assertEquals(NEW, Files.readString(target));
        assertEquals(List.of(link), written, "the path that was named is the one reported, once");
        try (Stream<Path> entries = Files.list(shared)) {
            assertEquals(List.of(target), entries.toList());
        }
        try (Stream<Path> entries = Files.list(module)) {
            assertEquals(List.of(link), entries.toList());
        }
    }

    /**
     * A link can be checked in before the file it names, or outlive that file when it is deleted to force a
     * regeneration. Update mode then creates the file the link names, the link stays, and read mode finds the
     * golden through it.
     */
    @Test
    void aDanglingSymbolicLinkInsideTheRootIsWrittenThroughAndKept(@TempDir Path root) throws Exception {
        Path shared = Files.createDirectory(Folder.SHARED.in(root));
        Path module = Files.createDirectory(Folder.MODULE.in(root));
        Path link = Files.createSymbolicLink(Golden.X.in(module), LINK_TO_SHARED);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.readOnly(loader), DIFF);
        }
        assertTrue(Files.isSymbolicLink(link), LINK_SURVIVES);
        assertEquals(LINK_TO_SHARED, Files.readSymbolicLink(link));
        assertEquals(NEW, Files.readString(Golden.X.in(shared)));
        assertEquals(List.of(link), written, "the path that was named is the one reported, once");
        try (Stream<Path> entries = Files.list(shared)) {
            assertEquals(List.of(Golden.X.in(shared)), entries.toList());
        }
        try (Stream<Path> entries = Files.list(module)) {
            assertEquals(List.of(link), entries.toList());
        }
    }

    /**
     * The file a dangling link names may lie behind a further link and under directories that do not exist
     * yet: update mode follows the whole chain and creates those directories, as it does for any golden.
     */
    @Test
    void aDanglingChainOfLinksHasTheDirectoriesOfItsFileCreated(@TempDir Path root) throws Exception {
        Path module = Files.createDirectory(Folder.MODULE.in(root));
        Path link = Files.createSymbolicLink(Golden.X.in(module), Path.of("../hop.dot"));
        Path hop = Files.createSymbolicLink(root.resolve("hop.dot"), LINK_TO_NESTED);
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            GoldenStore.assertMatches(Golden.MODULE_X.resource(), NEW,
                    GoldenOptions.readOnly(loader), DIFF);
        }
        assertEquals(Path.of("../hop.dot"), Files.readSymbolicLink(link));
        assertEquals(LINK_TO_NESTED, Files.readSymbolicLink(hop));
        assertEquals(NEW, Files.readString(root.resolve(LINK_TO_NESTED)));
        assertEquals(List.of(link), written);
    }

    /** A link to a directory above the source is followed the same way when that directory is missing. */
    @Test
    void aDanglingDirectoryLinkInsideTheRootIsWrittenThroughAndKept(@TempDir Path root) throws Exception {
        Path alias = Files.createSymbolicLink(Folder.ALIAS.in(root), Path.of(Folder.INSIDE.path()));
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenStore.assertMatches(Golden.ALIAS_X.resource(), NEW,
                    GoldenOptions.updating(loader, root, written::add), DIFF);
            GoldenStore.assertMatches(Golden.ALIAS_X.resource(), NEW,
                    GoldenOptions.readOnly(loader), DIFF);
        }
        assertTrue(Files.isSymbolicLink(alias), LINK_SURVIVES);
        assertEquals(Path.of(Folder.INSIDE.path()), Files.readSymbolicLink(alias));
        assertEquals(NEW, Files.readString(root.resolve("inside/nested/x.dot")));
        assertEquals(List.of(Golden.ALIAS_X.in(root)), written);
    }

    /**
     * A dangling link is held to the same containment as a link whose file exists: when what it names lies
     * outside the root, nothing is created there, neither the file nor a directory on the way to it.
     */
    @Test
    void aDanglingSymbolicLinkOutOfTheRootIsRejected(@TempDir Path root, @TempDir Path outside)
            throws Exception {
        Path module = Files.createDirectory(Folder.MODULE.in(root));
        Files.createSymbolicLink(Golden.X.in(module), Golden.X.in(outside));
        Files.createSymbolicLink(module.resolve("y.dot"), outside.resolve("missing/y.dot"));
        Files.createSymbolicLink(Folder.AWAY.in(root), outside.resolve("missing"));
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            for (Golden golden : List.of(Golden.MODULE_X, Golden.MODULE_Y, Golden.AWAY_X, Golden.AWAY_NESTED_X)) {
                IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                        () -> GoldenStore.assertMatches(golden.resource(), CONTENT,
                                GoldenOptions.updating(loader, root, written::add), DIFF),
                        golden.path());
                assertTrue(error.getMessage().contains("outside the source root"), error.getMessage());
            }
        }
        assertEquals(List.of(), written);
        try (Stream<Path> entries = Files.list(outside)) {
            assertEquals(List.of(), entries.toList());
        }
    }

    /**
     * Past a name that does not exist, only plain names can be created: a {@code .} or {@code ..} there names
     * nothing the file system resolves, and a {@code ..} would carry the write out of the root, creating the
     * directories it names on the way. The update fails before it creates anything.
     */
    @Test
    void aDanglingLinkThatStepsThroughAMissingDirectoryIsNotWritten(@TempDir Path temp) throws Exception {
        Path root = Files.createDirectory(Folder.ROOT.in(temp));
        Path outside = Files.createDirectory(Folder.OUTSIDE.in(temp));
        Path module = Files.createDirectory(Folder.MODULE.in(root));
        Files.createSymbolicLink(Golden.X.in(module), Path.of("../missing/../../outside/new/x.dot"));
        Files.createSymbolicLink(module.resolve("y.dot"), Path.of("../missing/./y.dot"));
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            for (Golden golden : List.of(Golden.MODULE_X, Golden.MODULE_Y)) {
                IllegalStateException error = assertThrows(IllegalStateException.class,
                        () -> GoldenStore.assertMatches(golden.resource(), CONTENT,
                                GoldenOptions.updating(loader, root, written::add), DIFF),
                        golden.path());
                assertInstanceOf(NoSuchFileException.class, error.getCause(), error.getMessage());
            }
        }
        assertEquals(List.of(), written);
        try (Stream<Path> entries = Files.list(root)) {
            assertEquals(List.of(module), entries.toList());
        }
        try (Stream<Path> entries = Files.list(outside)) {
            assertEquals(List.of(), entries.toList());
        }
    }

    @Test
    void concurrentExplicitOptionsKeepTheirLoadersRootsAndReportersIsolated(@TempDir Path temp)
            throws Exception {
        Path firstRoot = Files.createDirectory(temp.resolve("first"));
        Path secondRoot = Files.createDirectory(temp.resolve("second"));
        Files.writeString(Golden.X.in(firstRoot), "first old\n");
        Files.writeString(Golden.X.in(secondRoot), "second old\n");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<List<Path>> first = workers.submit(
                    () -> updateAndReadOwnGolden(firstRoot, "first new\n", ready, start));
            Future<List<Path>> second = workers.submit(
                    () -> updateAndReadOwnGolden(secondRoot, "second new\n", ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS), "both workers must reach the start gate");
            start.countDown();
            assertEquals(List.of(Golden.X.in(firstRoot)), first.get(5, TimeUnit.SECONDS));
            assertEquals(List.of(Golden.X.in(secondRoot)), second.get(5, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS), "golden workers must terminate");
        }
        assertEquals("first new\n", Files.readString(Golden.X.in(firstRoot)));
        assertEquals("second new\n", Files.readString(Golden.X.in(secondRoot)));
        for (Path root : List.of(firstRoot, secondRoot)) {
            try (Stream<Path> entries = Files.list(root)) {
                assertEquals(List.of(Golden.X.in(root)), entries.toList());
            }
        }
    }

    private static List<Path> updateAndReadOwnGolden(Path root, String content,
            CountDownLatch ready, CountDownLatch start) throws Exception {
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = loader(root)) {
            GoldenOptions update = GoldenOptions.updating(loader, root, written::add);
            GoldenOptions read = GoldenOptions.readOnly(loader);
            ready.countDown();
            assertTrue(start.await(5, TimeUnit.SECONDS), "start gate must open");
            GoldenStore.assertMatches(Golden.X.resource(), content, update, DIFF);
            GoldenStore.assertMatches(Golden.X.resource(), content, read, DIFF);
            assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.X.resource(), "must not overwrite\n", read, DIFF));
            assertThrows(GraphAssertionError.class,
                    () -> GoldenStore.assertMatches(Golden.ABSENT.resource(), "must not create\n", read, DIFF));
        }
        return written;
    }

    @Test
    void nullArgumentsAreProgrammingErrors() {
        GoldenOptions options = GoldenOptions.readOnly(GoldenStoreTest.class.getClassLoader());
        assertEquals(ArgumentError.NULL_RESOURCE.message(), assertThrows(NullPointerException.class,
                () -> GoldenStore.assertMatches(new GoldenResource(null), CONTENT, options, DIFF)).getMessage());
        assertEquals("resource", assertThrows(NullPointerException.class,
                () -> GoldenStore.assertMatches(null, CONTENT, options, DIFF)).getMessage());
        assertEquals("actual", assertThrows(NullPointerException.class,
                () -> GoldenStore.assertMatches(Golden.X.resource(), null, options, DIFF)).getMessage());
        assertEquals(ArgumentError.NULL_OPTIONS.message(), assertThrows(NullPointerException.class,
                () -> GoldenStore.assertMatches(Golden.X.resource(), CONTENT, null, DIFF)).getMessage());
        assertEquals("diff", assertThrows(NullPointerException.class,
                () -> GoldenStore.assertMatches(Golden.X.resource(), CONTENT, options, null)).getMessage());
        assertEquals("loader", assertThrows(NullPointerException.class,
                () -> GoldenOptions.readOnly(null)).getMessage());
        assertEquals("sourceRoot", assertThrows(NullPointerException.class,
                () -> GoldenOptions.updating(GoldenStoreTest.class.getClassLoader(), null, path -> { }))
                .getMessage());
        assertEquals("reporter", assertThrows(NullPointerException.class,
                () -> GoldenOptions.updating(GoldenStoreTest.class.getClassLoader(), Path.of("/tmp"), null))
                .getMessage());
    }

    // --- the configuration the properties describe --------------------------------------------------

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void defaultsUseTheContextClassLoaderAndReadEveryCallAnew(@TempDir Path root) {
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.clearUpdate();
            properties.clearRoot();
            GoldenOptions read = GoldenOptions.defaults();
            assertSame(Thread.currentThread().getContextClassLoader(), read.loader());
            assertFalse(read.update());
            assertEquals(Optional.empty(), read.sourceRoot());
            properties.update(true);
            properties.root(root);
            GoldenOptions update = GoldenOptions.defaults();
            assertTrue(update.update());
            assertEquals(Optional.of(root), update.sourceRoot());
            assertFalse(read.update(), "options already built must not follow the property");
        }
    }

    @Test
    @ResourceLock("contextClassLoader")
    void defaultsFallBackToTheLoaderOfThisModule() {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(null);
            assertSame(GoldenOptions.class.getClassLoader(), GoldenOptions.defaults().loader());
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void theUpdatePropertyAcceptsOnlyTrueAndFalse(@TempDir Path root) {
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.root(root);
            properties.update(false);
            assertFalse(GoldenOptions.defaults().update());
            for (String value : List.of("TRUE", "True", GoldenProperties.NEITHER_TRUE_NOR_FALSE, "1", "")) {
                properties.updateSpelled(value);
                IllegalArgumentException error =
                        assertThrows(IllegalArgumentException.class, GoldenOptions::defaults);
                assertTrue(error.getMessage().contains(GoldenOptions.UPDATE_PROPERTY), error.getMessage());
            }
        }
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void updateModeWithoutARootIsRefused() {
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.update(true);
            properties.clearRoot();
            IllegalStateException error =
                    assertThrows(IllegalStateException.class, GoldenOptions::defaults);
            assertTrue(error.getMessage().contains(GoldenOptions.ROOT_PROPERTY), error.getMessage());
        }
    }

    /**
     * Read mode never writes, so it never uses the root: a value that is not a path cannot fail it, and the
     * options it builds carry no root at all, however the property is set. Update mode needs the root and
     * refuses the same value when the options are built.
     */
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void theRootIsResolvedOnlyWhenUpdateModeNeedsIt(@TempDir Path root) throws Exception {
        String checkedIn = Files.readString(Path.of(
                GoldenStoreTest.class.getClassLoader().getResource(Golden.SIMPLE.path()).toURI()));
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.rootSpelled(GoldenProperties.NOT_A_PATH);
            properties.clearUpdate();
            assertEquals(Optional.empty(), GoldenOptions.defaults().sourceRoot());
            properties.update(false);
            GoldenOptions read = GoldenOptions.defaults();
            assertFalse(read.update());
            assertEquals(Optional.empty(), read.sourceRoot());
            GoldenStore.assertMatches(Golden.SIMPLE.resource(), checkedIn, read, DIFF);
            properties.root(root);
            assertEquals(Optional.empty(), GoldenOptions.defaults().sourceRoot());
            properties.rootSpelled(GoldenProperties.NOT_A_PATH);
            properties.update(true);
            assertThrows(IllegalArgumentException.class, GoldenOptions::defaults);
        }
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void aRelativeRootResolvesAgainstTheWorkingDirectory() {
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.update(true);
            properties.rootSpelled("src/./test/resources");
            assertEquals(Optional.of(Path.of("src/test/resources").toAbsolutePath().normalize()),
                    GoldenOptions.defaults().sourceRoot());
        }
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    @ResourceLock(Resources.SYSTEM_OUT)
    void theDefaultReporterPrintsTheAbsolutePathOfEveryWrite(@TempDir Path root) {
        PrintStream previousOut = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.update(true);
            properties.root(root);
            GoldenOptions options = GoldenOptions.defaults();
            System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), CONTENT, options, DIFF);
            // The file already holds this text, so nothing is written and nothing is printed.
            GoldenStore.assertMatches(Golden.GOLDEN_X.resource(), CONTENT, options, DIFF);
            GoldenStore.assertMatches(Golden.GOLDEN_Y.resource(), OTHER_CONTENT, options, DIFF);
        } finally {
            System.setOut(previousOut);
        }
        assertEquals("UPDATED " + Golden.GOLDEN_X.in(root) + System.lineSeparator()
                        + "UPDATED " + Golden.GOLDEN_Y.in(root) + System.lineSeparator(),
                buffer.toString(StandardCharsets.UTF_8));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void explicitOptionsReadNoProperty(@TempDir Path root, @TempDir Path other) {
        try (GoldenProperties properties = new GoldenProperties()) {
            properties.update(true);
            properties.root(root);
            ClassLoader loader = GoldenStoreTest.class.getClassLoader();
            GoldenOptions read = GoldenOptions.readOnly(loader);
            assertFalse(read.update());
            assertEquals(Optional.empty(), read.sourceRoot());
            assertSame(loader, read.loader());
            GoldenOptions update = GoldenOptions.updating(loader, other, path -> { });
            assertTrue(update.update());
            assertEquals(Optional.of(other), update.sourceRoot());
        }
    }

    private static URLClassLoader loader(Path root) throws Exception {
        return new URLClassLoader(new URL[] {root.toUri().toURL()}, null);
    }
}
