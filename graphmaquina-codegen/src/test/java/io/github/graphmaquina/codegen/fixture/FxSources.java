package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.name.TypeName;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The sources that several tests write for the types {@link Fx} names, each a whole file. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class FxSources {

    /** {@link Fx#ORDER}, an entity without members. */
    public static final String ORDER = "package fx; public class Order {}";

    /** {@link Fx#STATUS}, of {@link Fx#NEW} and {@link Fx#DONE}. */
    public static final String STATUS = "package fx; public enum Status { NEW, DONE }";

    /** {@link Fx#STATUS} with other constants. */
    public static final String STATUS_OF_A_DRAFT = "package fx; public enum Status { DRAFT, LIVE }";

    /** {@link Fx#DOC_TRANSITION}, of {@link Fx#SUBMIT}, {@link Fx#PUBLISH} and {@link Fx#ARCHIVE}. */
    public static final String DOC_TRANSITION = "package fx; public enum DocTransition { SUBMIT, PUBLISH, ARCHIVE }";

    /** {@link Fx#BASE}, a machine that leaves its entity and both of its enums to the one that extends it. */
    public static final String BASE = """
        package fx;
        import io.github.graphmaquina.api.Machine;
        public interface Base<T, U extends Enum<U>, V extends Enum<V>> extends Machine<T, U, V> {}
        """;

    /** {@link Fx#ORDERS}, a machine over {@link #ORDER}, {@link #STATUS} and {@link #DOC_TRANSITION}, on line 4. */
    public static final String ORDERS = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        import io.github.graphmaquina.api.Machine;
        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
        public interface Orders extends Machine<Order, Status, DocTransition> {}
        """;

    /** {@link Fx#ORDERS} over the same types, through {@link #BASE}, on line 3. */
    public static final String ORDERS_THROUGH_BASE = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
        public interface Orders extends Base<Order, Status, DocTransition> {}
        """;

    /** {@link Fx#DOC}, an entity without members. */
    public static final String DOC = "package fx; public class Doc {}";

    /** {@link Fx#DOC}, an entity that nests the enums of its machine. */
    public static final String DOC_WITH_ENUMS =
            "package fx; public class Doc { public enum Status { DRAFT } public enum Step { GO } }";

    /** {@link Fx#DOC_STATUS}. */
    public static final String DOC_STATUS = "package fx; public enum DocStatus { DRAFT, PUBLISHED }";

    /** {@link Fx#DOCS}, a machine over {@link Fx#DOC}, {@link Fx#DOC_STATUS} and {@link Fx#DOC_TRANSITION}. */
    public static final String DOCS = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        import io.github.graphmaquina.api.Machine;
        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
        public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
        """;

    /** {@link Fx#DOCS_GRAPH}, declared by the application where the generator would. */
    public static final String DOCS_GRAPH = "package fx; public final class DocsGraph {}";

    /** {@link Fx#HELPERS}, in whose file {@link Fx#DOC_REFS} is declared too, on line 3. */
    public static final String HELPERS_DECLARING_DOC_REFS = """
        package fx;
        public class Helpers {}
        final class DocRefs {}
        """;

    /** {@link Fx#DOC}, for the tests that compile with every warning of the documentation. */
    public static final String DOCUMENTED_DOC = """
        package fx;
        /** Entity type used by the generated vocabulary fixture. */ public class Doc { }
        """;

    /** {@link #DOCS}, for the same tests. */
    public static final String DOCUMENTED_DOCS = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        import io.github.graphmaquina.api.Machine;
        /** The Docs machine, whose vocabulary the tests generate. */
        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
        public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
        """;

    /** {@link #DOCS} with {@link Fx#PAGES} as its peer. */
    public static final String DOCS_WITH_A_PEER = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        import io.github.graphmaquina.annotation.GraphPeers;
        import io.github.graphmaquina.api.Machine;
        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
        @GraphPeers(Pages.class)
        public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
        """;

    /** {@link Fx#DOC_STATUS} with a review between its two states. */
    public static final String DOC_STATUS_WITH_A_REVIEW = """
        package fx;
        public enum DocStatus { DRAFT, REVIEW, PUBLISHED }
        """;

    /** {@link Fx#DOC_ACTIONS}, with the action of {@link Fx#PUBLISH}. */
    public static final String DOC_ACTIONS = """
        package fx;
        import io.github.graphmaquina.annotation.GraphAction;
        public class DocActions {
            @GraphAction
            public Doc publish(Doc doc) { return doc; }
        }
        """;

    /** {@link Fx#PAGES}, a machine over {@link Fx#PAGE}, {@link Fx#PAGE_STATUS} and {@link Fx#PAGE_TRANSITION}. */
    public static final String PAGES = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        import io.github.graphmaquina.api.Machine;
        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
        public interface Pages extends Machine<Page, PageStatus, PageTransition> {}
        """;

    /** {@link Fx#PAGE_STATUS}. */
    public static final String PAGE_STATUS = """
        package fx;
        public enum PageStatus { OPEN, CLOSED }
        """;

    /** {@link Fx#UNNAMEABLE}, a machine over types of the JDK. */
    public static final String UNNAMEABLE = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        import io.github.graphmaquina.api.Machine;
        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
        public interface _1machine extends Machine<String, Thread.State, java.time.DayOfWeek> {}
        """;

    /** {@link OtherPackages#LEGACY_DOCS_GRAPH}. */
    public static final String LEGACY_DOCS_GRAPH = """
        package legacy.fx;
        public final class DocsGraph {}
        """;

    /** The public class {@code type}, of the package {@code fx}, without members. */
    public static String emptyClass(TypeName type) {
        return "package fx; public class " + type.simpleName() + " {}";
    }
}
