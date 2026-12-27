package io.github.graphmaquina.codegen.fixture;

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
        @GenerateGraphApi
        public interface Orders extends Machine<Order, Status, DocTransition> {}
        """;

    /** {@link Fx#ORDERS} over the same types, through {@link #BASE}, on line 3. */
    public static final String ORDERS_THROUGH_BASE = """
        package fx;
        import io.github.graphmaquina.annotation.GenerateGraphApi;
        @GenerateGraphApi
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
        @GenerateGraphApi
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
}
