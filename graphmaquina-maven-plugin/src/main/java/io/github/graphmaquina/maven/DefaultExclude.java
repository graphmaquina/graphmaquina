package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.stream.Stream;

/**
 * The names the default excludes leave out of a source root: those of plexus-utils 4.0.2, in its order, which the
 * scanner of the compiler applies, and then those only Ant 1.10 names, whose list the generator applies when it walks a
 * whole root. They are the companions editors and copies from macOS leave beside a source, the files of version control
 * systems, and the directories of those systems.
 *
 * <p>Those the generator applies are a copy, which must change together with its owner,
 * {@code io.github.graphmaquina.codegen.source.Bootstrap}.</p>
 */
@RequiredArgsConstructor
enum DefaultExclude {

    BACKUP("*~", Extent.NAME, Reader.BOTH),
    AUTOSAVE("#*#", Extent.NAME, Reader.BOTH),
    LOCK(".#*", Extent.NAME, Reader.BOTH),
    TEMPORARY("%*%", Extent.NAME, Reader.BOTH),
    APPLE_DOUBLE("._*", Extent.NAME, Reader.BOTH),
    CVS("CVS", Extent.CONTENTS, Reader.BOTH),
    CVS_IGNORE(".cvsignore", Extent.NAME, Reader.BOTH),
    RCS("RCS", Extent.CONTENTS, Reader.SCANNER),
    SCCS("SCCS", Extent.CONTENTS, Reader.BOTH),
    SOURCE_SAFE("vssver.scc", Extent.NAME, Reader.BOTH),
    PROJECT_PJ("project.pj", Extent.NAME, Reader.SCANNER),
    SVN(".svn", Extent.CONTENTS, Reader.BOTH),
    ARCH(".arch-ids", Extent.CONTENTS, Reader.SCANNER),
    BZR(".bzr", Extent.CONTENTS, Reader.BOTH),
    MY_SCM(".MySCMServerInfo", Extent.NAME, Reader.SCANNER),
    DS_STORE(".DS_Store", Extent.NAME, Reader.BOTH),
    METADATA(".metadata", Extent.CONTENTS, Reader.SCANNER),
    HG(".hg", Extent.CONTENTS, Reader.BOTH),
    GIT(".git", Extent.CONTENTS, Reader.BOTH),
    GIT_IGNORE(".gitignore", Extent.NAME, Reader.BOTH),
    BIT_KEEPER("BitKeeper", Extent.CONTENTS, Reader.SCANNER),
    CHANGE_SET("ChangeSet", Extent.CONTENTS, Reader.SCANNER),
    DARCS("_darcs", Extent.CONTENTS, Reader.SCANNER),
    DARCS_REPOSITORY(".darcsrepo", Extent.CONTENTS, Reader.SCANNER),
    DARCS_BACKUP("-darcs-backup*", Extent.NAME, Reader.SCANNER),
    DARCS_TEMPORARY_MAIL(".darcs-temp-mail", Extent.NAME, Reader.SCANNER),
    GIT_ATTRIBUTES(".gitattributes", Extent.NAME, Reader.WALK),
    GIT_MODULES(".gitmodules", Extent.NAME, Reader.WALK),
    HG_IGNORE(".hgignore", Extent.NAME, Reader.WALK),
    HG_SUB(".hgsub", Extent.NAME, Reader.WALK),
    HG_SUB_STATE(".hgsubstate", Extent.NAME, Reader.WALK),
    HG_TAGS(".hgtags", Extent.NAME, Reader.WALK),
    BZR_IGNORE(".bzrignore", Extent.NAME, Reader.WALK);

    /** The name it leaves out in any directory, in which {@code *} stands for any characters. */
    private final String spelling;

    private final Extent extent;
    private final Reader reader;

    /** The patterns of the scanner of the compiler, in the order of plexus-utils. */
    static List<SourcePattern> scannerPatterns() {
        return Stream.of(values()).filter((DefaultExclude exclude) -> exclude.reader != Reader.WALK)
            .flatMap(DefaultExclude::patterns).toList();
    }

    /**
     * Whether a pattern of the scanner of the compiler that ends in {@code /**} names {@code directory}, so that it
     * reads nothing inside it, rather than leaving out only the files of that name.
     */
    static boolean scannerLeavesOutEverythingIn(PathName directory) {
        return Stream.of(values()).anyMatch((DefaultExclude exclude) -> exclude.reader != Reader.WALK
            && exclude.extent == Extent.CONTENTS && exclude.names(directory));
    }

    /** Whether the generator's walk of a whole root leaves out {@code directory}, with everything inside it. */
    static boolean walkLeavesOut(PathName directory) {
        return Stream.of(values()).anyMatch((DefaultExclude exclude) -> exclude.reader != Reader.SCANNER
            && exclude.names(directory));
    }

    private boolean names(PathName name) {
        return new SourcePatterns.NamePattern(spelling).matches(name);
    }

    private Stream<SourcePattern> patterns() {
        SourcePattern named = new SourcePattern("**/" + spelling);
        return extent == Extent.NAME ? Stream.of(named) : Stream.of(named, new SourcePattern(named + "/**"));
    }

    /** What the scanner of the compiler has a pattern of its own for, beside the name. */
    private enum Extent {

        /** Nothing else. */
        NAME,

        /** Everything inside the directory of that name. */
        CONTENTS
    }

    /** Who leaves the name out. */
    private enum Reader {

        /** The scanner of the compiler alone. */
        SCANNER,

        /** The generator's walk of a whole root alone. */
        WALK,

        /** The scanner and the walk. */
        BOTH
    }
}
