package io.github.graphmaquina.maven;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.PatternSyntaxException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pins {@link SourcePatterns} to the semantics of the directory scanner of maven-compiler-plugin, which decides
 * what javac compiles and therefore what the generator must parse. That scanner spells a path with the file separator
 * of the platform it runs on, so every test names the separator it matches for: {@code /}, or {@code \} as on
 * Windows. The differential tests compare the patterns with {@link PlexusScanner}, the scanner of plexus-utils 4.0.2
 * transcribed with its separator made a parameter, under both separators.
 */
class SourcePatternsTest {

    /** A source at the root. */
    private static final SourcePath ROOT_SOURCE = new SourcePath("Root.java");

    /** A source one directory below the root. */
    private static final SourcePath ORDERS = new SourcePath("fx/Orders.java");

    /** A source of the directory {@link #DRAFTS} selects. */
    private static final SourcePath DRAFT = new SourcePath("fx/drafts/Draft.java");

    /** A source outside {@code fx}. */
    private static final SourcePath OTHER = new SourcePath("other/Other.java");

    /** The carrier of a compilation, where the generator writes it. */
    private static final SourcePath CARRIER =
            new SourcePath("io/github/graphmaquina/generated/bootstrap/GraphCompilation0123456789abcdef.java");

    /** The pattern of everything below {@code fx/drafts}. */
    private static final String DRAFTS = "fx/drafts/**";

    /** A regular expression that does not compile: its group is never closed. */
    private static final String UNCLOSED = "%regex[a(b]";

    /** The include of what the generator writes outside the packages of the project, the carrier among it. */
    private static final String GENERATED = "io/github/graphmaquina/generated/**";

    /** The same include, starting with a separator. */
    private static final String LEADING_GENERATED = "/io/github/graphmaquina/generated/**";

    /**
     * The files of the tree the differential tests scan, their names separated by {@code /}: among them a name that
     * holds a surrogate pair, two characters to plexus-utils, and one that holds a line terminator.
     */
    private static final List<String> TREE = List.of(ROOT_SOURCE.value(), ORDERS.value(), DRAFT.value(),
            "fx/drafts/deeper/Deep.java", OTHER.value(), "io/Io.java", CARRIER.value(), "fx/._Junk.java",
            "fx/.git/Junk.java", "a b/Space.java", "fx/\uD83D\uDE00.java", "fx/a\nb.java");

    /**
     * The includes the differential tests try, one at a time: separators leading, doubled, trailing and of either
     * kind, the spellings {@code %ant[...]} and {@code %regex[...]}, too short ones among them, regular expressions
     * whose separators plexus-utils rewrites differently for each platform, and wildcards that meet a surrogate pair
     * or a line terminator.
     */
    private static final List<String> INCLUDES = List.of("**/*.java", "**", "fx/**", "/fx/**", "\\fx\\**",
            LEADING_GENERATED, GENERATED, "/**/*.java",
            "/*/Orders.java", "fx/drafts/", "/fx/drafts/", "fx\\", "%ant[/fx/**]", "%ant[fx/drafts/]", "%ant[*]",
            "%ant[**]", "%regex[fx/drafts/.*]", "%regex[fx\\\\drafts\\\\.*]", "%regex[fx\\/drafts\\/.*]",
            "%regex[[^/]*\\.java]", "%regex[\\]", "%regex[/]", "%regex[a/", "%regex[.*]", " fx/** ", "FX/**",
            "fx/Draft?.java", "io/**", "/io/**", "//fx//**", "*/*", "/*", "io/*/graphmaquina/**", "a b/**",
            "fx/?.java", "fx/??.java", "fx/a?b.java", "fx/*");

    /** The excludes the differential tests try, one at a time, beside each include and beside none. */
    private static final List<String> EXCLUDES = List.of("fx/drafts", DRAFTS, "/fx/drafts/**", "io/github",
            "%regex[.*Draft.*]", "%regex[fx/drafts]", "%regex[fx\\\\drafts]", "\\fx\\drafts\\", "/io",
            "**/deeper");

    @Test
    void aDoubleStarNameMatchesAnyNumberOfNamesNoneIncluded() {
        assertTrue(matches("**/*.java", ROOT_SOURCE, '/'));
        assertTrue(matches("**/*.java", new SourcePath("fx/deep/Nested.java"), '/'));
        assertTrue(matches("fx/**/Draft.java", new SourcePath("fx/Draft.java"), '/'));
        assertTrue(matches("fx/**/Draft.java", new SourcePath("fx/a/b/Draft.java"), '/'));
        assertFalse(matches("fx/**/Draft.java", new SourcePath("other/Draft.java"), '/'));
    }

    @Test
    void aStarAndAQuestionMarkStayWithinOneName() {
        assertTrue(matches("fx/*.java", ORDERS, '/'));
        assertFalse(matches("fx/*.java", DRAFT, '/'));
        assertTrue(matches("fx/Draft?.java", new SourcePath("fx/Draft1.java"), '/'));
        assertFalse(matches("fx/Draft?.java", new SourcePath("fx/Draft12.java"), '/'));
        assertTrue(matches("**/*Test*.java", new SourcePath("fx/OrdersTests.java"), '/'));
    }

    @Test
    void aTrailingSeparatorSelectsEverythingBelowAndNothingElseDoes() {
        assertTrue(matches("fx/drafts/", DRAFT, '/'));
        assertTrue(matches("fx\\drafts\\", new SourcePath("fx/drafts/deeper/Draft.java"), '/'));
        assertFalse(matches("fx/drafts", DRAFT, '/'));
    }

    /**
     * Matching a path ignores a leading separator of the pattern. Whether the scanner of the compiler reaches that
     * path is another question, which {@link #theScannerEntersADirectoryOnlyWhenAnIncludeMatchesItOrCouldMatchBelowIt}
     * answers: it reaches {@code fx/Orders.java} for {@code /fx/**}, which matches the directory {@code fx} itself.
     */
    @Test
    void matchingIsCaseSensitiveAndIgnoresALeadingSeparator() {
        assertFalse(matches("FX/**", ORDERS, '/'));
        assertTrue(matches("/fx/**", ORDERS, '/'));
    }

    @Test
    void regularExpressionsAndExplicitAntPatternsAreRead() {
        assertTrue(matches("%regex[fx/drafts/.*]", DRAFT, '/'));
        assertFalse(matches("%regex[drafts/.*]", DRAFT, '/'));
        assertTrue(matches("%ant[fx/drafts/**]", DRAFT, '/'));
    }

    /**
     * plexus-utils appends {@code **} to a pattern that ends with a separator before it unwraps {@code %ant[...]}, so
     * the rule applies to a plain pattern only: {@code %ant[fx/drafts/]} names the path {@code fx/drafts} itself, and
     * no file below it.
     */
    @Test
    void aTrailingSeparatorInsideAnAntPatternSelectsNothingBelowIt() {
        assertFalse(matches("%ant[fx/drafts/]", DRAFT, '/'));
        assertFalse(matches("%ant[fx\\drafts\\]", new SourcePath("fx/drafts/deeper/Draft.java"), '/'));
        assertTrue(matches("%ant[fx/drafts/]", new SourcePath("fx/drafts"), '/'));
    }

    /**
     * plexus-utils reads {@code %ant[...]} and {@code %regex[...]} only when at least two characters stand between
     * the brackets. A shorter one is a plain pattern, brackets included, so {@code %ant[*]} matches no source at the
     * root, while {@code %ant[**]} matches every source.
     */
    @Test
    void aSpelledPatternNeedsTwoCharactersBetweenItsBrackets() {
        assertFalse(matches("%ant[*]", ROOT_SOURCE, '/'));
        assertTrue(matches("%ant[*]", new SourcePath("%ant[Root]"), '/'));
        assertTrue(matches("%ant[**]", ORDERS, '/'));
    }

    /**
     * Where the file separator is {@code /}, plexus-utils turns every pair of backslashes of a {@code %regex[...]}
     * pattern into the separator, so an escaped backslash of the regular expression stands for a separator.
     */
    @Test
    void anEscapedBackslashOfARegularExpressionStandsForASeparator() {
        assertTrue(matches("%regex[fx\\\\drafts\\\\.*]", DRAFT, '/'));
        assertFalse(matches("%regex[fx\\\\drafts\\\\.*]", ORDERS, '/'));
    }

    /**
     * A regular expression that does not compile fails, as {@link String#matches} fails over it, only when a path is
     * matched against it, and again each time: not when the patterns are held, not for a path that an include before
     * it already matches, not for an exclude of a path that no include matches, and not when the scanner asks whether
     * an include could match below a directory, which a regular expression always could.
     */
    @Test
    void anExpressionThatDoesNotCompileFailsOnlyWhenAPathIsMatchedAgainstIt(@TempDir Path root) throws IOException {
        SourcePatterns invalid = patterns(List.of(UNCLOSED), List.of(), '/');

        assertTrue(invalid.narrow());
        assertEquals(List.of(), invalid.select(root.resolve("absent")));
        assertThrows(PatternSyntaxException.class, () -> invalid.selects(ROOT_SOURCE));
        assertThrows(PatternSyntaxException.class, () -> invalid.selects(ROOT_SOURCE));
        assertThrows(PatternSyntaxException.class, () -> matches(UNCLOSED, ROOT_SOURCE, '/'));
        assertTrue(patterns(List.of("**", UNCLOSED), List.of(), '/').selects(ORDERS));
        assertFalse(patterns(List.of("fx/**"), List.of(UNCLOSED), '/')
                .selects(OTHER));
        assertEquals(Optional.empty(), patterns(List.of("/other", UNCLOSED), List.of("other"), '/')
                .skippedDirectory(OTHER));
    }

    /**
     * plexus-utils trims a pattern with {@link String#trim()}, which removes the control characters and the space
     * around it and keeps any other white space, such as an em space.
     */
    @Test
    void aPatternIsTrimmedTheWayStringTrimTrimsIt() {
        assertTrue(matches("\u0001 fx/** \t", ORDERS, '/'));
        assertFalse(matches("\u2003fx/**", ORDERS, '/'));
    }

    @Test
    void selectsTheJavaSourcesIncludedAndNotExcluded(@TempDir Path root) throws IOException {
        writeEmpty(root, ORDERS, DRAFT, new SourcePath("fx/notes.txt"), OTHER);

        SourcePatterns patterns = patterns(List.of("fx/**"), List.of(DRAFTS), '/');

        assertTrue(patterns.narrow());
        assertEquals(List.of(root.resolve(ORDERS.value())), patterns.select(root));
        assertEquals(List.of(), patterns.select(root.resolve("absent")));
        assertFalse(patterns(List.of(), List.of(), '/').narrow());
    }

    /**
     * The scanner of the compiler enters a directory below the root only when an include matches that directory and
     * no exclude does, or when an include could match a path below it, which plexus-utils judges false for every
     * include that starts with a separator where the file separator is {@code /}. Such an include still matches a path
     * as if it had no leading separator, so {@code /fx/**} selects the sources under {@code fx}, a directory it
     * matches, while {@code /io/github/graphmaquina/generated/**} selects nothing, since it matches no directory above
     * those sources, and {@code /**}{@code /*.java} selects only the sources at the root. An excluded directory is
     * entered only when an include could match a path below it. Every selection here is the one the DirectoryScanner
     * of plexus-utils 4.0.2 makes where the file separator is {@code /}.
     */
    @Test
    void theScannerEntersADirectoryOnlyWhenAnIncludeMatchesItOrCouldMatchBelowIt(@TempDir Path root)
            throws IOException {
        writeEmpty(root, ROOT_SOURCE, ORDERS, DRAFT, OTHER, CARRIER);
        List<Path> fx = List.of(root.resolve(ORDERS.value()), root.resolve(DRAFT.value()));

        assertEquals(fx, patterns(List.of("/fx/**", LEADING_GENERATED), List.of(), '/')
                .select(root));
        assertEquals(fx, patterns(List.of("\\fx\\**", "\\io\\github\\graphmaquina\\generated\\**"),
                List.of(), '/').select(root));
        assertEquals(List.of(root.resolve(ORDERS.value()), root.resolve(DRAFT.value()),
                root.resolve(CARRIER.value())), patterns(List.of("/fx/**", GENERATED),
                List.of(), '/').select(root));
        assertEquals(List.of(root.resolve(ROOT_SOURCE.value())), patterns(List.of("/**/*.java"), List.of(), '/')
                .select(root));
        assertEquals(List.of(), patterns(List.of("/io/**"), List.of("io/github"), '/').select(root));
        assertEquals(List.of(root.resolve(ORDERS.value())), patterns(List.of("/fx/**"),
                List.of("fx/drafts"), '/').select(root));
        assertEquals(fx, patterns(List.of("fx/**"), List.of("fx/drafts"), '/').select(root));
        assertEquals(List.of(root.resolve(CARRIER.value())), patterns(List.of(LEADING_GENERATED,
                "%regex[nothing.*]"), List.of(), '/').select(root));
    }

    /**
     * Whether one source is selected, which the check of the carrier asks before the carrier exists, follows the same
     * walk: an include that matches the path is not enough when the scanner never enters a directory above it, as
     * where the file separator is {@code /}, and the first such directory is named.
     */
    @Test
    void oneSourceIsSelectedOnlyWhenTheScannerEntersEveryDirectoryAboveIt() {
        SourcePatterns leading = patterns(List.of(LEADING_GENERATED), List.of(), '/');
        SourcePatterns plain = patterns(List.of(GENERATED), List.of(), '/');

        assertTrue(matches(LEADING_GENERATED, CARRIER, '/'));
        assertFalse(leading.selects(CARRIER));
        assertEquals(Optional.of(new SourcePath("io")), leading.skippedDirectory(CARRIER));
        assertTrue(plain.selects(CARRIER));
        assertEquals(Optional.empty(), plain.skippedDirectory(CARRIER));
        assertEquals(Optional.of(new SourcePath("io/github")),
                patterns(List.of("/io/**"), List.of("io/github"), '/').skippedDirectory(CARRIER));
    }

    /**
     * Where the file separator is {@code \}, as on Windows, plexus-utils turns every {@code /} of an include into
     * {@code \} before it reads the include, and judges whether the include could match below a directory a second
     * time, over the separator {@code /}, which the include then no longer starts with. So an include that starts with
     * a separator lets the scanner into a directory as if it had none: {@code /io/github/graphmaquina/generated/**}
     * selects the carrier, which the scanner reaches through every directory above it, {@code /fx/**} the drafts under
     * the excluded directory {@code fx/drafts}, and {@code /**}{@code /*.java} every source. Every selection here is
     * the one plexus-utils 4.0.2 makes on such a platform.
     */
    @Test
    void whereTheSeparatorIsABackslashAnIncludeThatStartsWithOneLetsTheScannerIn(@TempDir Path root)
            throws IOException {
        writeEmpty(root, ROOT_SOURCE, ORDERS, DRAFT, OTHER, CARRIER);
        List<Path> fx = List.of(root.resolve(ORDERS.value()), root.resolve(DRAFT.value()));
        SourcePatterns leading = patterns(List.of(LEADING_GENERATED), List.of(), '\\');

        assertTrue(leading.selects(CARRIER));
        assertEquals(Optional.empty(), leading.skippedDirectory(CARRIER));
        assertEquals(List.of(root.resolve(ORDERS.value()), root.resolve(DRAFT.value()),
                root.resolve(CARRIER.value())), patterns(List.of("/fx/**", LEADING_GENERATED),
                List.of(), '\\').select(root));
        assertEquals(fx, patterns(List.of("/fx/**"), List.of("fx/drafts"), '\\').select(root));
        assertEquals(List.of(root.resolve(ROOT_SOURCE.value()), root.resolve(ORDERS.value()),
                root.resolve(DRAFT.value()), root.resolve(CARRIER.value()), root.resolve(OTHER.value())),
                patterns(List.of("/**/*.java"), List.of(), '\\').select(root));
    }

    /**
     * plexus-utils rewrites the separators of a {@code %regex[...]} pattern for the platform, and matches it against
     * the path spelled with the file separator: where that is {@code /}, every pair of backslashes becomes {@code /};
     * where it is {@code \}, every {@code /} becomes a pair of backslashes, an escaped backslash. Either way {@code /}
     * and an escaped backslash stand for the separator. An escaped {@code /}, which Java reads as {@code /}, becomes
     * three backslashes where the separator is {@code \}, a literal backslash followed by an escape of the next
     * character, so {@code fx\/drafts\/.*} matches the drafts only where the separator is {@code /}.
     */
    @Test
    void aRegularExpressionIsRewrittenForTheSeparatorOfThePlatform() {
        assertTrue(matches("%regex[fx/drafts/.*]", DRAFT, '\\'));
        assertTrue(matches("%regex[fx\\\\drafts\\\\.*]", DRAFT, '\\'));
        assertTrue(matches("%regex[fx\\/drafts\\/.*]", DRAFT, '/'));
        assertFalse(matches("%regex[fx\\/drafts\\/.*]", DRAFT, '\\'));
    }

    /**
     * Under either separator, the patterns select exactly the files of a tree that the scanner of plexus-utils
     * includes with them: each of {@link #INCLUDES}, or none, beside each of {@link #EXCLUDES}, or none.
     */
    @Test
    void selectsTheFilesTheScannerOfPlexusUtilsIncludesUnderEitherSeparator() {
        for (char separator : new char[] {'/', '\\'}) {
            for (List<String> includes : listsOfOne(INCLUDES)) {
                for (List<String> excludes : listsOfOne(EXCLUDES)) {
                    SourcePatterns patterns = patterns(includes, excludes, separator);
                    Set<String> selected = selectedFiles(patterns);

                    assertEquals(new PlexusScanner(includes, excludes, separator).includedFiles(Set.copyOf(TREE)),
                            selected, "separator " + separator + ", includes " + includes + ", excludes " + excludes);
                }
            }
        }
    }

    /**
     * Under either separator, a pattern matches the path of a file exactly when the scanner of plexus-utils finds that
     * file included by it, whatever the directories above it.
     */
    @Test
    void matchesAPathAsTheScannerOfPlexusUtilsMatchesItUnderEitherSeparator() {
        List<String> patterns = new ArrayList<>(INCLUDES);
        patterns.addAll(EXCLUDES);
        for (char separator : new char[] {'/', '\\'}) {
            for (String pattern : patterns) {
                PlexusScanner scanner = new PlexusScanner(List.of(pattern), List.of(), separator);
                for (String path : TREE) {
                    assertEquals(scanner.isIncluded(path), matches(pattern, new SourcePath(path), separator),
                            "separator " + separator + ", pattern " + pattern + ", path " + path);
                }
            }
        }
    }

    /**
     * plexus-utils also judges whether an include could match below a directory with every backslash of the path read
     * as a separator, so a directory named {@code \fx} counts as {@code /fx}, which an include that starts with a
     * separator can match the start of. The test runs only where the separator is {@code /}, and is aborted where such
     * a name cannot be created.
     */
    @Test
    void aBackslashInTheNameOfADirectoryIsAlsoReadAsASeparator(@TempDir Path root) throws IOException {
        assumeTrue(File.separatorChar == '/', "a backslash is a separator here");
        Path named = root.resolve("\\fx/Y.java");
        try {
            Files.createDirectories(named.getParent());
            Files.writeString(named, "", StandardCharsets.UTF_8);
        } catch (InvalidPathException | FileSystemException unsupported) {
            Assumptions.abort("a directory named \\fx cannot be created here: " + unsupported);
        }
        Files.createDirectories(root.resolve("other"));
        Files.writeString(root.resolve("other/Y.java"), "", StandardCharsets.UTF_8);

        assertEquals(List.of(named), patterns(List.of("/*/Y.java"), List.of(), '/').select(root));
    }

    @Test
    void theDefaultExcludesAreThoseOfPlexusUtilsInItsOrder() {
        assertEquals(PlexusScanner.DEFAULTEXCLUDES,
                DefaultExclude.scannerPatterns().stream().map(SourcePattern::toString).toList());
    }

    /**
     * The scanner of the compiler adds the default excludes of plexus-utils on top of the excludes of an execution,
     * so the files these patterns select leave out, as javac leaves them out, an AppleDouble companion, an editor's
     * lock file, a darcs backup and anything inside the directory of a version control system, plexus-utils' longer
     * list of them included. A root the execution does not narrow is selected this way only when javac compiles a
     * source under it that the generator's walk leaves out or that walk would fail on a directory it cannot list;
     * otherwise it is handed to the generator whole, and the generator walks it with Ant's default excludes, not with
     * plexus-utils' longer list.
     */
    @Test
    void leavesOutWhatTheDefaultExcludesName(@TempDir Path root) throws IOException {
        for (String excluded : List.of("fx/._Orders.java", "fx/.#Orders.java", ".git/fx/Junk.java",
                "fx/.svn/Junk.java", "fx/.hg/Junk.java", "fx/.bzr/Junk.java", "fx/CVS/Junk.java", "fx/SCCS/Junk.java",
                "fx/RCS/Junk.java", "fx/BitKeeper/Junk.java", "fx/ChangeSet/Junk.java", "fx/_darcs/Junk.java",
                "fx/.metadata/Junk.java", "fx/.arch-ids/Junk.java", "fx/.darcsrepo/Junk.java",
                "fx/-darcs-backup1.java")) {
            writeEmpty(root, new SourcePath(excluded));
        }
        writeEmpty(root, ORDERS);

        SourcePatterns patterns = patterns(List.of(), List.of(DRAFTS), '/');

        assertEquals(List.of(root.resolve(ORDERS.value())), patterns.select(root));
    }

    /**
     * A symbolic link that leads back into a directory the walk is already inside is skipped, as the generator's
     * own walk skips it, so the walk ends and selects every source once. The test is aborted where symbolic links
     * cannot be created.
     */
    @Test
    void skipsALinkThatLeadsBackIntoADirectoryTheWalkIsInside(@TempDir Path root) throws IOException {
        writeEmpty(root, ORDERS);
        SymbolicLinks.createOrAbort(root.resolve("fx/again"), root.resolve("fx"));

        SourcePatterns patterns = patterns(List.of(), List.of(DRAFTS), '/');

        assertEquals(List.of(root.resolve(ORDERS.value())), patterns.select(root));
    }

    /**
     * The scanner of the compiler reads a directory it cannot list as an empty one, so such a directory fails no
     * selection: the sources beside it are selected, and none inside it. The test is aborted where the directory can
     * still be listed, as by a user who may read anything.
     */
    @Test
    void skipsADirectoryThatCannotBeListed(@TempDir Path root) throws IOException {
        writeEmpty(root, ORDERS, new SourcePath("fx/locked/Locked.java"));
        Path locked = root.resolve("fx/locked");
        try {
            assumeTrue(MavenFixture.forbidListing(locked), "the directory can still be listed here");

            SourcePatterns patterns = patterns(List.of(), List.of(DRAFTS), '/');

            assertEquals(List.of(root.resolve(ORDERS.value())), patterns.select(root));
        } finally {
            MavenFixture.allowListing(locked);
        }
    }

    /** The files of {@link #TREE} that {@code patterns} select, one by one. */
    private static Set<String> selectedFiles(SourcePatterns patterns) {
        Set<String> selected = new TreeSet<>();
        for (String file : TREE) {
            if (patterns.selects(new SourcePath(file))) {
                selected.add(file);
            }
        }
        return selected;
    }

    /** The empty list, followed by a list of each of {@code patterns} alone. */
    private static List<List<String>> listsOfOne(List<String> patterns) {
        List<List<String>> lists = new ArrayList<>();
        lists.add(List.of());
        for (String pattern : patterns) {
            lists.add(List.of(pattern));
        }
        return lists;
    }

    /** Writes each of {@code sources} below {@code root}, without a character in it. */
    private static void writeEmpty(Path root, SourcePath... sources) throws IOException {
        for (SourcePath source : sources) {
            Path file = root.resolve(source.value());
            Files.createDirectories(file.getParent());
            Files.writeString(file, "", StandardCharsets.UTF_8);
        }
    }

    /** {@link SourcePatterns#matches} for a pattern as a POM spells it. */
    private static boolean matches(String pattern, SourcePath path, char separator) {
        return SourcePatterns.matches(new SourcePattern(pattern), path, separator);
    }

    /** The patterns of an execution whose POM spells its includes and its excludes so. */
    private static SourcePatterns patterns(List<String> includes, List<String> excludes, char separator) {
        return new SourcePatterns(includes.stream().map(SourcePattern::new).toList(),
                excludes.stream().map(SourcePattern::new).toList(), separator);
    }
}
