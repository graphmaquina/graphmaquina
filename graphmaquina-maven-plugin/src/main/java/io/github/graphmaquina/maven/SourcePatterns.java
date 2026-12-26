package io.github.graphmaquina.maven;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The includes and excludes one compiler execution selects its sources with, matched the way the directory
 * scanner of maven-compiler-plugin matches them, so that the generator parses exactly the sources javac compiles.
 *
 * <p>That scanner, the one of plexus-utils, spells the path of a source relative to its source root with the file
 * separator of the platform the build runs on, {@code /} or {@code \}, and rewrites every pattern for that separator
 * before it reads it, so some of the rules below depend on the separator. The patterns are matched for the separator
 * they are given, which the build gives as {@link java.io.File#separatorChar}.</p>
 *
 * <p>A pattern is matched against the path of a source relative to its source root, one name at a time and
 * case-sensitively: {@code *} stands for any run of characters within a name, line terminators included, {@code ?}
 * for one character, a whole name {@code **} for any number of names, none included, and a pattern that ends with a
 * separator for everything below it. A character is one UTF-16 {@code char}, as plexus-utils counts it, so a
 * surrogate pair takes two {@code ?}. Either separator is accepted, and empty names, a leading separator included,
 * are ignored. A pattern spelled {@code %regex[...]} is a regular expression over the whole relative path, its names
 * separated by the file separator. plexus-utils rewrites it first: where the separator is {@code /}, every pair of
 * backslashes becomes {@code /}; where it is {@code \}, every {@code /} becomes a pair of backslashes, which the
 * expression reads as one backslash. So {@code /} and a pair of backslashes stand for the separator on either
 * platform, while an expression that escapes a {@code /}, such as {@code fx\/drafts\/.*}, selects the drafts only
 * where the separator is {@code /}: where it is {@code \}, the escape applies to the first of the two backslashes
 * the {@code /} became. One spelled {@code %ant[...]} is the pattern between the brackets, read without the rule
 * for a trailing separator, which plexus-utils applies to the whole pattern before it unwraps one:
 * {@code %ant[fx/drafts/]} matches the path {@code fx/drafts} alone, and no file below it. Either spelling needs at
 * least two characters between its brackets; a shorter one is a plain pattern, brackets included, although one that
 * starts with {@code %regex[} has its separators rewritten as an expression's are, not as a plain pattern's. A
 * pattern is trimmed as {@link String#trim()} trims it. Without includes every source is included.</p>
 *
 * <p>The scanner reaches a source only through the directories above it, and it enters a directory below the root
 * only when an include matches that directory and no exclude does, or when an include could match a path below
 * it. plexus-utils judges that a regular expression always could, and asks it of any other include twice: over the
 * path of the directory spelled with the file separator, and over that path with every backslash read as {@code /},
 * with {@code /} as the separator. Each time the include could when it starts with the separator of that question
 * exactly when the path does, and its names match the names of the directory one by one, up to its first
 * {@code **} or to the last name of the directory, whichever comes first. A relative path never starts with a
 * separator. Where the file separator is {@code /}, an include that starts with a separator therefore matches a path
 * as if it had none, but never lets the scanner into a directory it does not match itself: {@code /fx/**} selects
 * the sources under {@code fx}, a directory it matches, {@code /io/github/graphmaquina/generated/**} alone selects
 * nothing, as it matches none of the directories above those sources, and an excluded directory is entered only
 * when an include could match a path below it. Where the file separator is {@code \}, plexus-utils has turned every
 * {@code /} of such an include into {@code \}, so the include does not start with {@code /}, and the second question
 * lets the scanner in as if the include had no leading separator: {@code /io/github/graphmaquina/generated/**}
 * selects the sources under {@code io/github/graphmaquina/generated}. Without includes every directory is
 * entered.</p>
 *
 * <p>The scanner of the compiler cannot be reused here: Maven does not export plexus-utils to the realm of a
 * plugin, and this plugin depends on nothing but the generator. Its default excludes are applied on top of the
 * excludes of the execution, as that scanner applies them: the source scanner of plexus-compiler-api 2.16.2,
 * which maven-compiler-plugin 3.15.0 uses, calls {@code DirectoryScanner.addDefaultExcludes()}. The list is the
 * one of plexus-utils 4.0.2, the version plexus-compiler 2.16.2 manages. Besides the Ant default excludes, which
 * Gradle and the generator's own walk apply, it leaves out the directories {@code RCS}, {@code BitKeeper},
 * {@code ChangeSet}, {@code _darcs}, {@code .metadata}, {@code .arch-ids} and {@code .darcsrepo}, and the files
 * {@code -darcs-backup*}.</p>
 *
 * <p>Those extra entries only take effect when this plugin lists files. A root the execution does not narrow is
 * handed to the generator whole, unless javac compiles a source under it inside a directory whose name a default
 * exclude names, such as {@code old~}, which this scanner enters while the generator's walk leaves it out with
 * everything inside it, or the generator's walk would fail on a directory that cannot be listed, which this scanner
 * reads as an empty one. The generator walks a root handed whole with Ant's default excludes, not with plexus-utils'
 * longer list: a file under such a root inside one of those directories, or named {@code -darcs-backup*}, is read
 * by the generator although javac never compiles it.</p>
 */
final class SourcePatterns {

    private static final String REGEX_PREFIX = "%regex[";
    private static final String ANT_PREFIX = "%ant[";

    /**
     * The default excludes of plexus-utils 4.0.2, in its order: the companions editors and copies from macOS leave
     * beside a source, the files of version control systems, and their directories with everything inside them.
     */
    private static final List<SourcePattern> DEFAULT_EXCLUDES = Stream.of("**/*~", "**/#*#", "**/.#*", "**/%*%",
            "**/._*", "**/CVS", "**/CVS/**", "**/.cvsignore", "**/RCS", "**/RCS/**", "**/SCCS", "**/SCCS/**",
            "**/vssver.scc", "**/project.pj", "**/.svn", "**/.svn/**", "**/.arch-ids", "**/.arch-ids/**", "**/.bzr",
            "**/.bzr/**", "**/.MySCMServerInfo", "**/.DS_Store", "**/.metadata", "**/.metadata/**", "**/.hg",
            "**/.hg/**", "**/.git", "**/.git/**", "**/.gitignore", "**/BitKeeper", "**/BitKeeper/**", "**/ChangeSet",
            "**/ChangeSet/**", "**/_darcs", "**/_darcs/**", "**/.darcsrepo", "**/.darcsrepo/**", "**/-darcs-backup*",
            "**/.darcs-temp-mail").map(SourcePattern::new).toList();

    private final List<ScannerPattern> includes;
    private final List<ScannerPattern> excludes;

    /** {@link #DEFAULT_EXCLUDES}, read for {@link #separator}. */
    private final List<ScannerPattern> defaultExcludes;

    /** The file separator of the platform the scanner of the compiler runs on, {@code /} or {@code \}. */
    private final char separator;

    /**
     * Holds the patterns of one execution, and the default excludes, each read here, once, for {@code separator}:
     * normalized, then compiled when it is a regular expression, or unwrapped and split into its names otherwise.
     *
     * @param includes the patterns of the sources it compiles, none meaning every source
     * @param excludes the patterns of the sources it leaves out
     * @param separator the file separator of the platform the build runs on, {@code /} or {@code \}
     */
    SourcePatterns(List<SourcePattern> includes, List<SourcePattern> excludes, char separator) {
        this.includes = read(List.copyOf(includes), separator);
        this.excludes = read(List.copyOf(excludes), separator);
        this.defaultExcludes = read(DEFAULT_EXCLUDES, separator);
        this.separator = separator;
    }

    /**
     * Whether a default exclude that ends in {@code /**} names {@code directory}, so that the scanner of the compiler
     * reads nothing inside it, rather than leaving out only the files of that name.
     */
    static boolean leavesOutEverythingIn(PathName directory) {
        return DEFAULT_EXCLUDES.contains(new SourcePattern("**/" + directory + "/**"));
    }

    /**
     * Whether these patterns narrow the sources of a root at all. When they do not, javac compiles every Java
     * source under the root that the default excludes of its scanner leave. A root the execution does not narrow
     * is handed to the generator whole, unless javac compiles a source under it that the generator's walk leaves out
     * or that walk would fail on a directory it cannot list, and the generator walks it with Ant's default excludes,
     * not with plexus-utils' longer list; the class description says what that leaves in.
     *
     * @return {@code true} if the execution declares includes or excludes
     */
    boolean narrow() {
        return !includes.isEmpty() || !excludes.isEmpty();
    }

    /**
     * The Java sources under {@code root} these patterns select, in sorted order, following symbolic links as the
     * scanner of the compiler follows them, entering only the directories it enters, and leaving out what the
     * default excludes name.
     *
     * <p>A link that leads back into a directory the walk is already inside is skipped, as the generator's own walk
     * skips it, so the walk ends. The scanner of the compiler follows such a link instead, again and again until
     * the file system refuses to resolve the path, and so lists the files below it once more under every longer
     * path. javac reads a file once whatever paths name it, so both select the same files. A directory that cannot be
     * listed, the root included, is read as an empty one, as the scanner of the compiler reads it.</p>
     *
     * @param root a source root of the compilation
     * @return the selected files, none when the root does not exist
     * @throws IOException if the root, or a directory below it, fails while it is being listed
     */
    List<Path> select(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        List<Path> selected = new ArrayList<>();
        Files.walkFileTree(root, EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE,
                new SimpleFileVisitor<Path>() {

                    @Override
                    public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                        return directory.equals(root) || entered(scannerPath(root, directory))
                                ? FileVisitResult.CONTINUE
                                : FileVisitResult.SKIP_SUBTREE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                        if (attributes.isRegularFile() && file.getFileName().toString().endsWith(SourcePath.JAVA_SUFFIX)
                                && matched(scannerPath(root, file))) {
                            selected.add(file);
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException failure) {
                        return FileVisitResult.CONTINUE;
                    }
                });
        selected.sort(Comparator.<Path>naturalOrder());
        return List.copyOf(selected);
    }

    /**
     * Whether the scanner of the compiler selects the source at {@code path} under a root that holds it: whether it
     * enters every directory on the way to it, and the patterns include it and exclude it neither here nor by
     * default.
     *
     * @param path the path of a source relative to its root
     * @return {@code true} if javac compiles that source
     */
    boolean selects(SourcePath path) {
        return skippedDirectory(path).isEmpty() && matched(scannerPath(path, separator));
    }

    /**
     * The first directory on the way from a root to {@code path} that the scanner of the compiler does not enter, so
     * that it never reaches that path.
     *
     * @param path a path relative to its root
     * @return that directory, relative to the root; empty when the scanner enters every directory above the path
     */
    Optional<SourcePath> skippedDirectory(SourcePath path) {
        List<PathName> names = names(path);
        for (int depth = 1; depth < names.size(); depth++) {
            List<PathName> directory = names.subList(0, depth);
            if (!entered(ScannerPath.of(directory, separator))) {
                return Optional.of(SourcePath.of(directory));
            }
        }
        return Optional.empty();
    }

    /**
     * Whether the scanner of the compiler, once it reaches the directory at the relative {@code path}, enters it: when
     * the patterns include it and exclude it neither here nor by default, or when an include could match a path below
     * it. Without includes it enters every directory.
     */
    private boolean entered(ScannerPath path) {
        return includes.isEmpty() || matched(path)
                || includes.stream().anyMatch((ScannerPattern pattern) -> pattern.couldMatchBelow(path));
    }

    /** Whether the relative {@code path} is included, and excluded neither here nor by default. */
    private boolean matched(ScannerPath path) {
        boolean included = includes.isEmpty()
                || includes.stream().anyMatch((ScannerPattern pattern) -> pattern.matches(path));
        return included && excludes.stream().noneMatch((ScannerPattern pattern) -> pattern.matches(path))
                && defaultExcludes.stream().noneMatch((ScannerPattern pattern) -> pattern.matches(path));
    }

    /** The path of {@code file} relative to {@code root} as the scanner spells it. */
    private ScannerPath scannerPath(Path root, Path file) {
        List<PathName> names = new ArrayList<>();
        for (Path name : root.relativize(file)) {
            names.add(new PathName(name.toString()));
        }
        return ScannerPath.of(names, separator);
    }

    /** The relative {@code path} as the scanner spells it with {@code separator}. */
    private static ScannerPath scannerPath(SourcePath path, char separator) {
        return ScannerPath.of(names(path), separator);
    }

    /** The names of {@code path}, empty ones left out. */
    private static List<PathName> names(SourcePath path) {
        return split(path.value(), '/').map(PathName::new).toList();
    }

    /**
     * Whether a relative path matches one pattern of the compiler, on a platform whose file separator is
     * {@code separator}. The pattern is read anew on every call.
     *
     * @param pattern an include or exclude, as the POM spells it
     * @param path a path relative to its source root
     * @param separator the file separator of the platform the build runs on, {@code /} or {@code \}
     * @return {@code true} if the pattern selects that path
     */
    static boolean matches(SourcePattern pattern, SourcePath path, char separator) {
        return ScannerPattern.of(pattern, separator).matches(scannerPath(path, separator));
    }

    /** Each of {@code patterns}, read for the file separator {@code separator}, in their order. */
    private static List<ScannerPattern> read(List<SourcePattern> patterns, char separator) {
        return patterns.stream().map((SourcePattern pattern) -> ScannerPattern.of(pattern, separator)).toList();
    }

    /**
     * One of the two tests of {@link ScannerPattern#couldMatchBelow}: whether the include {@code antSpelling}, whose
     * names are {@code pattern}, starts with the separator of {@code path} exactly when that path does, and its names
     * match the names of the path one by one, up to its first {@code **} or to the last name of the path, whichever
     * comes first.
     */
    private static boolean startMatches(String antSpelling, List<NamePattern> pattern, ScannerPath path) {
        if (!path.startsLike(antSpelling)) {
            return false;
        }
        List<PathName> directory = path.names();
        int at = 0;
        while (at < pattern.size() && at < directory.size()) {
            if (pattern.get(at).equals(NamePattern.ANY_NAMES)) {
                return true;
            }
            if (!pattern.get(at).matches(directory.get(at))) {
                return false;
            }
            at++;
        }
        return at == directory.size() || at < pattern.size();
    }

    /**
     * {@code pattern} normalized as plexus-utils normalizes the whole pattern before it reads the spelling inside it,
     * for the file separator {@code separator}: trimmed; then, in a pattern that starts with {@code %regex[}, every
     * pair of backslashes turned into {@code /} where the separator is {@code /}, and every {@code /} into a pair of
     * backslashes where it is {@code \}; in any other pattern, every occurrence of the other separator turned into
     * {@code separator}, after which {@code **} is appended to it when it ends with the separator.
     */
    private static String normalized(SourcePattern pattern, char separator) {
        String normalized = pattern.value().trim();
        if (normalized.startsWith(REGEX_PREFIX)) {
            return separator == '\\' ? normalized.replace("/", "\\\\") : normalized.replace("\\\\", "/");
        }
        normalized = normalized.replace(separator == '/' ? '\\' : '/', separator);
        return normalized.endsWith(String.valueOf(separator)) ? normalized + "**" : normalized;
    }

    /** The Ant pattern a normalized pattern that is no regular expression stands for, unwrapped from {@code %ant[]}. */
    private static String ant(String spelling) {
        return spelled(spelling, ANT_PREFIX)
            ? spelling.substring(ANT_PREFIX.length(), spelling.length() - 1)
            : spelling;
    }

    /**
     * Whether plexus-utils reads the pattern {@code spelling} as spelled with {@code prefix}: it starts with that
     * prefix, ends with {@code ]} and holds at least two characters between them.
     */
    private static boolean spelled(String spelling, String prefix) {
        return spelling.length() > prefix.length() + 2 && spelling.startsWith(prefix) && spelling.endsWith("]");
    }

    /** The parts of {@code spelling}, a path or a pattern, that {@code separator} separates, empty ones left out. */
    private static Stream<String> split(String spelling, char separator) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        for (int at = 0; at <= spelling.length(); at++) {
            if (at == spelling.length() || spelling.charAt(at) == separator) {
                if (at > start) {
                    parts.add(spelling.substring(start, at));
                }
                start = at + 1;
            }
        }
        return parts.stream();
    }

    /** {@code expression} compiled; empty when it does not compile. */
    private static Optional<Pattern> compiled(String expression) {
        try {
            return Optional.of(Pattern.compile(expression));
        } catch (PatternSyntaxException invalid) {
            return Optional.empty();
        }
    }

    /** Whether the names of the pattern from {@code next} on match the names of the path from {@code at} on. */
    private static boolean matches(List<NamePattern> pattern, int next, List<PathName> path, int at) {
        if (next == pattern.size()) {
            return at == path.size();
        }
        if (pattern.get(next).equals(NamePattern.ANY_NAMES)) {
            for (int skipped = at; skipped <= path.size(); skipped++) {
                if (matches(pattern, next + 1, path, skipped)) {
                    return true;
                }
            }
            return false;
        }
        return at < path.size() && pattern.get(next).matches(path.get(at))
                && matches(pattern, next + 1, path, at + 1);
    }

    /**
     * The path of a file or a directory relative to its source root, as the scanner of the compiler spells it: its
     * names separated by the file separator of the platform the build runs on, where a {@link SourcePath} always uses
     * {@code /}. It is split into its names once, for every pattern it is matched against.
     *
     * @param spelling the path
     * @param separator the file separator it is spelled with
     * @param names the names that separator separates in it, empty ones left out
     */
    private record ScannerPath(String spelling, char separator, List<PathName> names) {

        /** The path {@code spelling}, read for the file separator {@code separator}. */
        static ScannerPath of(String spelling, char separator) {
            return new ScannerPath(spelling, separator, split(spelling, separator).map(PathName::new).toList());
        }

        /** The path of {@code names}, spelled with {@code separator}. */
        static ScannerPath of(List<PathName> names, char separator) {
            return of(names.stream().map(PathName::value).collect(Collectors.joining(String.valueOf(separator))),
                separator);
        }

        /** Whether both this path and the pattern {@code patternSpelling} start with the separator, or neither does. */
        boolean startsLike(String patternSpelling) {
            String start = String.valueOf(separator);
            return patternSpelling.startsWith(start) == spelling.startsWith(start);
        }
    }

    /**
     * One name of an Ant pattern, between two of its separators.
     *
     * @param value the name, in which {@code *} and {@code ?} stand for other characters
     */
    private record NamePattern(String value) {

        /** The name that stands for any number of names, none included, rather than for one. */
        static final NamePattern ANY_NAMES = new NamePattern("**");

        @Override
        public String toString() {
            return value;
        }

        /**
         * Whether one name of a path matches this one, as {@code SelectorUtils.match} of plexus-utils
         * matches it, one {@code char} at a time: {@code *} stands for any run of chars, line terminators included, and
         * {@code ?} for one char, so a character outside the Basic Multilingual Plane, a surrogate pair, takes two.
         */
        boolean matches(PathName path) {
            String name = path.value();
            int next = 0;
            int at = 0;
            int star = -1;
            int resumed = 0;
            while (at < name.length()) {
                if (next < value.length() && value.charAt(next) == '*') {
                    star = next++;
                    resumed = at;
                } else if (next < value.length()
                        && (value.charAt(next) == '?' || value.charAt(next) == name.charAt(at))) {
                    next++;
                    at++;
                } else if (star >= 0) {
                    next = star + 1;
                    at = ++resumed;
                } else {
                    return false;
                }
            }
            while (next < value.length() && value.charAt(next) == '*') {
                next++;
            }
            return next == value.length();
        }
    }

    /**
     * One include or exclude as the scanner of the compiler reads it for one file separator, read once: normalized,
     * then, when it is spelled {@code %regex[...]}, the regular expression it stands for, compiled, and otherwise the
     * Ant pattern it stands for, unwrapped from {@code %ant[...]}, with the names of that pattern.
     *
     * @param expression the regular expression a pattern spelled {@code %regex[...]} stands for; empty for any other
     * @param regex that expression compiled; empty for any other pattern, and for an expression that does not compile,
     *     which then fails, as {@link String#matches} fails over it, each time a path is matched against it
     * @param antSpelling the Ant pattern any other pattern stands for; empty for a regular expression
     * @param antNames the names of that Ant pattern, empty ones left out; none for a regular expression
     */
    private record ScannerPattern(Optional<String> expression, Optional<Pattern> regex, String antSpelling,
            List<NamePattern> antNames) {

        /** {@code pattern} as the scanner reads it for the file separator {@code separator}. */
        static ScannerPattern of(SourcePattern pattern, char separator) {
            String normalized = normalized(pattern, separator);
            if (spelled(normalized, REGEX_PREFIX)) {
                String expression = normalized.substring(REGEX_PREFIX.length(), normalized.length() - 1);
                return new ScannerPattern(Optional.of(expression), compiled(expression), "", List.of());
            }
            String ant = ant(normalized);
            return new ScannerPattern(Optional.empty(), Optional.empty(), ant,
                split(ant, separator).map(NamePattern::new).toList());
        }

        /**
         * Whether a relative path matches this pattern.
         *
         * @param path the path, spelled with the separator this pattern is read for
         */
        boolean matches(ScannerPath path) {
            if (expression.isPresent()) {
                return regex.isPresent() ? regex.get().matcher(path.spelling()).matches()
                    : path.spelling().matches(expression.get());
            }
            return SourcePatterns.matches(antNames, 0, path.names(), 0);
        }

        /**
         * Whether plexus-utils judges that this include could match a path below the directory at the relative
         * {@code path}, which lets its scanner into that directory: a regular expression always could; any other
         * include could when either of two tests passes, one over the path as the scanner spells it, with
         * its separator, and one over the path with every backslash read as {@code /}, with {@code /} as the
         * separator. A relative path never starts with a separator, so where that separator is {@code /}, an
         * include that starts with one passes neither test, and the second only differs from the first for a name
         * that holds a backslash. Where it is {@code \}, the include, its separators rewritten to {@code \}, does not
         * start with {@code /}, so the second test reads it as if it had no leading separator.
         *
         * @param path the path of the directory, spelled with the separator this include is read for
         */
        boolean couldMatchBelow(ScannerPath path) {
            if (expression.isPresent()) {
                return true;
            }
            return startMatches(antSpelling, antNames, path)
                    || startMatches(antSpelling, antNames, ScannerPath.of(path.spelling().replace('\\', '/'), '/'));
        }
    }
}
