package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The names that the fixtures of package {@code fx} share: its types, their files, their states and transitions, and
 * the compilations and the tool version that go with them. These types exist only in the sources a test writes and in
 * what is generated for them, so no class of the test JVM names them: each is written here once, as the name it is, so
 * that a state where a transition goes, or a misspelled type, does not compile.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Fx {

    public static final PackageName PACKAGE = new PackageName("fx");
    /** The directory of the package below a root of sources. */
    public static final Path DIRECTORY = Path.of("fx");
    /** The compilation of most fixtures of the package. */
    public static final CompilationId COMPILATION = new CompilationId("fx:test:main");
    /** The compilation of the fixtures that are read and never published. */
    public static final CompilationId DEMO = new CompilationId("fx:demo:main");

    /** The version of the tool in the manifests a test makes up, which is not the version of the tool under test. */
    public static final ToolVersion TOOL = new ToolVersion("2.0.0-test");

    /** The property under which an entity holds its state. */
    public static final MemberName STATUS_PROPERTY = new MemberName("status");

    /** The entity of the machine {@link #ORDERS}. */
    public static final TypeName ORDER = new TypeName("fx.Order");
    /** {@link #ORDER} as a parameter or an entity renders it. */
    public static final RenderedType RENDERED_ORDER = new RenderedType("fx.Order");
    /** The state enum of {@link #ORDERS}, of {@link #NEW} and {@link #DONE}. */
    public static final TypeName STATUS = new TypeName("fx.Status");
    public static final TypeName ORDERS = new TypeName("fx.Orders");
    /** The file of {@link #ORDERS} below its source root. */
    public static final SourcePath ORDERS_PATH = new SourcePath("fx/Orders.java");
    public static final TypeName ORDER_TRANSITION = new TypeName("fx.OrderTransition");

    /** The entity of the machine {@link #DOCS}. */
    public static final TypeName DOC = new TypeName("fx.Doc");
    /** {@link #DOC} as a parameter or an entity renders it. */
    public static final RenderedType RENDERED_DOC = new RenderedType("fx.Doc");
    public static final TypeName DOC_STATUS = new TypeName("fx.DocStatus");
    /** The transition enum of both machines, of {@link #SUBMIT}, {@link #PUBLISH} and {@link #ARCHIVE}. */
    public static final TypeName DOC_TRANSITION = new TypeName("fx.DocTransition");
    public static final TypeName DOCS = new TypeName("fx.Docs");
    /** The file of {@link #DOCS} below its source root. */
    public static final SourcePath DOCS_PATH = new SourcePath("fx/Docs.java");
    public static final TypeName DOC_ACTIONS = new TypeName("fx.DocActions");
    /** A second machine over the types of {@link #DOCS}. */
    public static final TypeName PAGES = new TypeName("fx.Pages");

    /** The vocabulary generated for {@link #DOCS}, and the annotations it declares. */
    public static final TypeName DOCS_GRAPH = new TypeName("fx.DocsGraph");
    /** The source of {@link #DOCS_GRAPH} below the root it is generated in. */
    public static final RelativePath DOCS_GRAPH_SOURCE = new RelativePath("fx/DocsGraph.java");
    public static final TypeName DEFINITION = new TypeName("fx.DocsGraph.Definition");
    public static final TypeName STATE_POLICY = new TypeName("fx.DocsGraph.StatePolicy");
    public static final TypeName STATE_POLICIES = new TypeName("fx.DocsGraph.StatePolicies");
    public static final TypeName TRANSITION = new TypeName("fx.DocsGraph.Transition");
    public static final TypeName TRANSITIONS = new TypeName("fx.DocsGraph.Transitions");
    public static final TypeName RECOVERY = new TypeName("fx.DocsGraph.Recovery");
    public static final TypeName REJECT = new TypeName("fx.DocsGraph.Reject");
    public static final TypeName AUTOMATIC_ORDER = new TypeName("fx.DocsGraph.AutomaticOrder");
    public static final TypeName AUTOMATIC_ORDERS = new TypeName("fx.DocsGraph.AutomaticOrders");
    public static final TypeName CHOICE = new TypeName("fx.DocsGraph.Choice");
    public static final TypeName CHECK = new TypeName("fx.DocsGraph.Check");
    public static final TypeName REJECTS = new TypeName("fx.DocsGraph.Rejects");
    /** The vocabulary generated for the pair of {@link #DOCS} and its peer {@link #PAGES}. */
    public static final TypeName DOCS_PAGES = new TypeName("fx.DocsPages");
    /** The companion the annotation processor generates for {@link #DOCS}. */
    public static final TypeName DOCS_COMPANION = new TypeName("fx.Docs_");
    /** The references containers generated for {@link #DOC} and {@link #DOC_ACTIONS}. */
    public static final TypeName DOC_REFS = new TypeName("fx.DocRefs");
    public static final TypeName DOC_ACTIONS_REFS = new TypeName("fx.DocActionsRefs");

    public static final TypeName BASE = new TypeName("fx.Base");
    public static final TypeName BASE_ACTIONS = new TypeName("fx.BaseActions");
    public static final TypeName HANDLERS = new TypeName("fx.Handlers");
    public static final TypeName HELPERS = new TypeName("fx.Helpers");
    public static final TypeName HOLDER = new TypeName("fx.Holder");
    public static final TypeName HOLDER_STATUS = new TypeName("fx.Holder.Status");
    public static final TypeName HOST = new TypeName("fx.Host");
    public static final TypeName OUTER = new TypeName("fx.Outer");
    public static final TypeName PAYMENT_ACTIONS = new TypeName("fx.PaymentActions");
    public static final TypeName SHOP = new TypeName("fx.Shop");
    /** The source that uses what was generated for the others. */
    public static final TypeName USAGE = new TypeName("fx.Usage");

    public static final StateName NEW = new StateName("NEW");
    public static final StateName DONE = new StateName("DONE");
    /** The first state of a document, in the fixtures whose enum has it. */
    public static final StateName DRAFT = new StateName("DRAFT");

    public static final TransitionName SUBMIT = new TransitionName("SUBMIT");
    public static final TransitionName PUBLISH = new TransitionName("PUBLISH");
    public static final TransitionName ARCHIVE = new TransitionName("ARCHIVE");
}
