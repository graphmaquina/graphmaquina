package io.github.graphmaquina.maven;

import java.util.List;
import java.util.stream.Stream;

/**
 * The sources and the patterns that {@link SourcePatternsTest} and {@link SourcePatternsReferenceTest} both compare,
 * the one with the scanner of plexus-utils and the other with a reference of its own.
 */
final class PatternSamples {

    /** A source at the root. */
    static final SourcePath ROOT_SOURCE = new SourcePath("Root.java");

    /** A source one directory below the root. */
    static final SourcePath ORDERS = new SourcePath("fx/Orders.java");

    /** The directory that {@link #DRAFTS} selects, which as a pattern matches itself alone. */
    static final String DRAFTS_DIRECTORY = "fx/drafts";

    /** The pattern of everything below {@link #DRAFTS_DIRECTORY}. */
    static final String DRAFTS = "fx/drafts/**";

    /** The same pattern, with the separator at the end that stands for the two stars. */
    static final String TRAILING_DRAFTS = "fx/drafts/";

    /** {@link #TRAILING_DRAFTS} spelled as an Ant pattern, which plexus-utils does not complete. */
    static final String ANT_DRAFTS = "%ant[fx/drafts/]";

    /** A regular expression that does not compile: its group is never closed. */
    static final String UNCLOSED_REGEX = "%regex[a(b]";

    /** Spellings that plexus-utils reads as plain patterns: too short between the brackets, or never closed. */
    static final List<String> PLAIN_SPELLINGS = List.of("%ant[*]", "%ant[**]", "%regex[/]", "%regex[\\]", "%regex[a/");

    /** A source of {@link #DRAFTS_DIRECTORY}. */
    static final SourcePath DRAFT = new SourcePath("fx/drafts/Draft.java");

    /** A source outside {@code fx}. */
    static final SourcePath OTHER = new SourcePath("other/Other.java");

    /** A file beside {@link #ORDERS} that is no source. */
    static final SourcePath NOTES = new SourcePath("fx/notes.txt");

    /** A source that the default excludes leave out. */
    static final SourcePath IN_CVS = new SourcePath("fx/CVS/Junk.java");

    /** The files, their names separated by {@code /}, of every tree the two tests scan. */
    static final List<String> TREE = List.of(ROOT_SOURCE.value(), ORDERS.value(), DRAFT.value(),
            "fx/drafts/deeper/Deep.java", OTHER.value(), "io/Io.java", "fx/._Junk.java", "fx/.git/Junk.java",
            "a b/Space.java");

    /** The pattern of every source. */
    private static final String EVERY_SOURCE = "**/*.java";

    /** Includes that let the scanner reach many sources. */
    static final List<String> WIDE_INCLUDES = List.of(EVERY_SOURCE, "**", "fx/**", "/fx/**", "\\fx\\**",
            "*/*", "/*", "%regex[.*]", "%regex[fx/.*]", "io/*/graphmaquina/**", TRAILING_DRAFTS, "/**/*.java", "io/**",
            "%ant[fx/**]");

    /** Excludes that leave out some of those sources. */
    static final List<String> NARROW_EXCLUDES = List.of(DRAFTS_DIRECTORY, DRAFTS, "/fx/drafts/**", "io/github",
            "%regex[.*Draft.*]", "%regex[fx/drafts]", "%regex[fx\\\\drafts]", "\\fx\\drafts\\", "/io",
            "**/deeper", EVERY_SOURCE);

    private PatternSamples() { }

    /** {@code own} after {@code shared}, in one list. */
    static List<String> with(List<String> shared, String... own) {
        return Stream.concat(shared.stream(), Stream.of(own)).toList();
    }
}
