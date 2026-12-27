package io.github.graphmaquina.gradle;

import lombok.AllArgsConstructor;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The default excludes of Ant 1.10, which Gradle leaves out of every source directory unless a settings script changes
 * them through Ant's {@code DirectoryScanner}. Of the Java sources of a directory, they leave out what the generator
 * leaves out when it walks that directory whole: the names are a copy, which {@code Bootstrap}, in
 * {@code graphmaquina-codegen}, owns for that walk.
 */
@AllArgsConstructor
enum DefaultExclude {

    BACKUP("*~"),
    AUTOSAVE("#*#"),
    LOCK(".#*"),
    TEMPORARY("%*%"),
    APPLE_DOUBLE("._*"),
    CVS("CVS", Extent.CONTENTS),
    CVS_IGNORE(".cvsignore"),
    SCCS("SCCS", Extent.CONTENTS),
    SOURCE_SAFE("vssver.scc"),
    SVN(".svn", Extent.CONTENTS),
    GIT(".git", Extent.CONTENTS),
    GIT_ATTRIBUTES(".gitattributes"),
    GIT_IGNORE(".gitignore"),
    GIT_MODULES(".gitmodules"),
    HG(".hg", Extent.CONTENTS),
    HG_IGNORE(".hgignore"),
    HG_SUB(".hgsub"),
    HG_SUB_STATE(".hgsubstate"),
    HG_TAGS(".hgtags"),
    BZR(".bzr", Extent.CONTENTS),
    BZR_IGNORE(".bzrignore"),
    DS_STORE(".DS_Store");

    /** The name it leaves out in any directory, in which {@code *} stands for any characters. */
    private final String spelling;

    private final Extent extent;

    DefaultExclude(String spelling) {
        this(spelling, Extent.NAME);
    }

    /** The patterns of all of them, as Ant writes them. */
    static Set<AntPattern> allPatterns() {
        return Arrays.stream(values()).flatMap(DefaultExclude::patterns).collect(Collectors.toUnmodifiableSet());
    }

    private Stream<AntPattern> patterns() {
        AntPattern named = new AntPattern("**/" + spelling);
        return extent == Extent.NAME ? Stream.of(named) : Stream.of(named, new AntPattern(named + "/**"));
    }

    /** What Ant has a pattern of its own for, beside the name. */
    private enum Extent {

        /** Nothing else. */
        NAME,

        /** Everything inside the directory of that name. */
        CONTENTS
    }
}
