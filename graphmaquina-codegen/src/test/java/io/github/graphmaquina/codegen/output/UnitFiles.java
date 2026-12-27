package io.github.graphmaquina.codegen.output;

import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.TypeName;
import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The files that several tests of this package put in the output roots or look for there, each by its path below the
 * root it stands under, and the types they belong to. An inventory lists these very paths, so they are written out.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class UnitFiles {

    /** What the simple name of every {@link #CARRIER} starts with, before the digest of its compilation. */
    static final String CARRIER_PREFIX = "GraphCompilation";
    /** The unit in which the generator says what compilation its sources belong to. */
    static final TypeName CARRIER =
            new TypeName("io.github.graphmaquina.generated.bootstrap.GraphCompilation0123456789abcdef");
    static final RelativePath CARRIER_SOURCE =
            new RelativePath("io/github/graphmaquina/generated/bootstrap/GraphCompilation0123456789abcdef.java");
    static final RelativePath CARRIER_CLASS =
            new RelativePath("io/github/graphmaquina/generated/bootstrap/GraphCompilation0123456789abcdef.class");

    /** The class files of {@link Fx#DOCS_GRAPH}, and of the one class it nests in these fixtures. */
    static final RelativePath DOCS_GRAPH_CLASS = new RelativePath("fx/DocsGraph.class");
    static final RelativePath TRANSITION_CLASS = new RelativePath("fx/DocsGraph$Transition.class");

    /** The class file of a top-level class named as if {@link Fx#DOCS_GRAPH} nested it. */
    static final RelativePath NAMED_ALIKE_CLASS = new RelativePath("fx/DocsGraph$Manual.class");
    /** The class file of a class no generation owns. */
    static final RelativePath MANUAL_CLASS = new RelativePath("fx/Manual.class");

    /** The files of {@link Fx#DOCS_COMPANION}. */
    static final RelativePath COMPANION_SOURCE = new RelativePath("fx/Docs_.java");
    static final RelativePath COMPANION_CLASS = new RelativePath("fx/Docs_.class");

    /** A companion of an earlier compilation, with a nested builder. */
    static final TypeName OLD = new TypeName("fx.Old_");
    static final RelativePath OLD_SOURCE = new RelativePath("fx/Old_.java");
    static final RelativePath OLD_CLASS = new RelativePath("fx/Old_.class");
    static final RelativePath OLD_BUILDER_CLASS = new RelativePath("fx/Old_$Builder.class");

    /** What another annotation processor wrote beside {@link #OLD}. */
    static final TypeName OTHER = new TypeName("fx.Other_");
    static final RelativePath OTHER_SOURCE = new RelativePath("fx/Other_.java");
    static final RelativePath OTHER_CLASS = new RelativePath("fx/Other_.class");

    /** A type somebody wrote by hand in the generated source output. */
    static final TypeName HANDWRITTEN = new TypeName("fx.Handwritten");
    /** {@link Fx#DOCS_GRAPH} in another case. */
    static final TypeName DOCS_GRAPH_IN_ANOTHER_CASE = new TypeName("fx.Docsgraph");

    /** The references of the nested host {@code fx.Outer.Inner}, as a former version of the generator named them. */
    static final TypeName PRIOR_REFS = new TypeName("fx.Outer_InnerRefs");
    static final RelativePath PRIOR_REFS_SOURCE = new RelativePath("fx/Outer_InnerRefs.java");
    static final RelativePath PRIOR_REFS_CLASS = new RelativePath("fx/Outer_InnerRefs.class");
    static final RelativePath PRIOR_SYMBOL_CLASS = new RelativePath("fx/Outer_InnerRefs$__id.class");
    /** A type written by hand whose name starts like {@link #PRIOR_REFS}. */
    static final TypeName PRIOR_MANUAL = new TypeName("fx.Outer_InnerRefsManual");

    /** The texts of files that the generator did not write. */
    static final String NOT_GENERATED = "// not generated\n";
    static final String BY_HAND = "// written by hand\n";
    /** What declares {@link #DOCS_GRAPH_IN_ANOTHER_CASE}, in a source of the application. */
    static final String DOCS_GRAPH_IN_ANOTHER_CASE_TEXT = "package fx;\nfinal class Docsgraph {}\n";

    /** A second link to a file that the test reads after the generator replaced the file. */
    static final Path SNAPSHOT = Path.of("snapshot.json");
}
