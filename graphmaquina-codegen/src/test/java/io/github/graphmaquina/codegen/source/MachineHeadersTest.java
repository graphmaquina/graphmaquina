package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.util.JavacTask;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.Jdk;
import io.github.graphmaquina.codegen.fixture.OtherPackages;
import io.github.graphmaquina.codegen.fixture.Refusal;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.fixture.Shop;
import io.github.graphmaquina.codegen.fixture.Unnamed;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacOption;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that a machine facade is specialized to its entity, its state enum, its transition enum, the
 * constants of both and its peers, and that its marker gives the enum of its rejection reasons.
 */
class MachineHeadersTest {

    /** A second machine over the types of {@link Fx#ORDERS}, which names it its peer. */
    private static final TypeName BILLS = new TypeName("fx.Bills");
    private static final String BILLS_SOURCE =
            "package fx; public interface Bills extends Base<Order, Status, DocTransition> {}";
    private static final TypeName STEP = new TypeName("fx.Step");
    private static final String STEP_SOURCE = "package fx; public enum Step { PUBLISH }";
    private static final TypeName HOLDER_ID = new TypeName("fx.Holder.Id");
    private static final TypeName HOLDER_ORDER = new TypeName("fx.Holder.Order");

    /** A state enum that {@code fx} reaches by an on-demand import. */
    private static final TypeName B_STATUS = new TypeName("b.Status");
    /** The type of another package that {@code fx} imports on demand too, named like {@link #B_STATUS}. */
    private static final TypeName A_STATUS = new TypeName("a.Status");
    /** {@link Shop#ORDER}, an entity that nests the enums of its machine. */
    private static final String ORDER_WITH_ENUMS =
            "package shop; public class Order { public enum Status { OPEN } public enum Step { GO } }";

    /** The machine whose marker names, or fails to name, the enum of its reasons. */
    private static final TypeName TICKETS = new TypeName("shop.Tickets");
    /** The marker of {@link #TICKETS}, without its elements. */
    private static final String MARKER = "@GenerateGraphApi";
    /** An enum of reasons of another package than {@link #TICKETS}. */
    private static final TypeName SHORTAGE = new TypeName("stock.Shortage");

    @TempDir
    Path directory;

    @Test
    void resolvesEntityStateAndConstantsThroughAGenericBase() {
        Map<TypeName, String> sources = Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, FxSources.BASE,
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Orders extends Base<Order, Status, DocTransition> {
                        default void probe() { MissingGeneratedType.run(); }
                    }
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            GraphDescriptor descriptor = MachineHeaders.resolve(index, Fx.ORDERS);
            assertEquals(Fx.RENDERED_ORDER, descriptor.entityType());
            assertEquals(Fx.STATUS, descriptor.stateType());
            assertEquals(List.of(Fx.NEW, Fx.DONE), descriptor.states());
            assertEquals(Fx.DOC_TRANSITION, descriptor.transitionType());
            assertEquals(List.of(Fx.SUBMIT, Fx.PUBLISH, Fx.ARCHIVE), descriptor.transitions());
            assertEquals(List.of(), descriptor.peers());
            assertEquals(Fx.ORDERS_PATH, descriptor.origin().path());
            assertEquals(3L, descriptor.origin().line());
        }
    }

    @Test
    void resolvesPeersDeclaredAsClassLiterals() {
        Map<TypeName, String> sources = new LinkedHashMap<>(Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, FxSources.BASE,
                BILLS, BILLS_SOURCE,
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers({Bills.class})
                    public interface Orders extends Base<Order, Status, DocTransition> {}
                    """));
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            assertEquals(List.of(BILLS),
                    MachineHeaders.resolve(index, Fx.ORDERS).peers());
        }
    }

    /**
     * A peer named twice, here once by its simple name and once by its canonical name, would generate the
     * vocabulary of one pair twice, so it is refused as the duplicated peer it is, at the annotation that names it.
     */
    @Test
    void refusesAPeerDeclaredTwice() {
        Map<TypeName, String> sources = new LinkedHashMap<>(Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, FxSources.BASE,
                BILLS, BILLS_SOURCE,
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers({Bills.class, fx.Bills.class})
                    public interface Orders extends Base<Order, Status, DocTransition> {}
                    """));
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> MachineHeaders.resolve(index, Fx.ORDERS));

            assertEquals(DiagnosticCode.SG608, failure.code());
            assertEquals("fx.Bills is declared twice as a peer of fx.Orders", failure.getMessage());
            assertEquals(Fx.ORDERS_PATH, failure.location().orElseThrow().path());
            assertEquals(5L, failure.location().orElseThrow().line());
        }
    }

    /** Each of several peers is kept, in the order the annotation names them. */
    @Test
    void resolvesEveryPeerInTheOrderDeclared() {
        TypeName acts = new TypeName("fx.Acts");
        Map<TypeName, String> sources = machine();
        sources.put(BILLS, BILLS_SOURCE);
        sources.put(acts,
                "package fx; public interface Acts extends Base<Order, Status, DocTransition> {}");
        sources.put(Fx.ORDERS, peered("Bills.class, Acts.class"));
        List<SourceUnit> units = SourceDeclarations.parse(directory, SourceFiles.write(directory, sources));

        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            assertEquals(List.of(BILLS, acts),
                    MachineHeaders.resolve(index, Fx.ORDERS).peers());
        }
    }

    /** A base in the body of a generic type names the member type that hides a type parameter of that one. */
    @Test
    void readsTheMemberTypeABaseNamesOverATypeParameter() {
        Map<TypeName, String> sources = machine();
        sources.put(Fx.ORDERS, """
                package fx;
                @io.github.graphmaquina.annotation.GenerateGraphApi(
                    reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                public interface Orders extends Bases.Held {}
                """);
        sources.put(new TypeName("fx.Bases"), """
                package fx;
                public class Bases<Change> {
                    public enum Change { PUBLISH }
                    public interface Held extends Base<Order, Status, Change> {}
                }
                """);
        List<SourceUnit> units = SourceDeclarations.parse(directory, SourceFiles.write(directory, sources));

        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            assertEquals(new TypeName("fx.Bases.Change"),
                    MachineHeaders.resolve(index, Fx.ORDERS).transitionType());
        }
    }

    /** A peer no source and no classpath entry declares is reported at the annotation that names it. */
    @Test
    void reportsAPeerNoDeclarationResolves() {
        Map<TypeName, String> sources = machine();
        sources.put(Fx.ORDERS, peered("Missing.class"));

        CodegenException failure = refusal(sources, Fx.ORDERS);

        assertEquals("the peer machine Missing declared by fx.Orders is unresolved", failure.getMessage());
        assertEquals(5L, failure.location().orElseThrow().line());
    }

    /** Only a declared type can be an entity; the refusal spells the argument, unless the facade passes none. */
    @Test
    void reportsAnEntityThatIsNoDeclaredType() {
        assertEquals("the entity type of fx.Orders is not a declared type: fx.Order[]",
                refusal(machineOver("Order[]"), Fx.ORDERS).getMessage());

        Map<TypeName, String> raw = machine();
        raw.put(Fx.ORDERS, "package fx; public interface Orders extends io.github.graphmaquina.api.Machine {}");
        assertEquals("the entity type of fx.Orders is not a declared type",
                refusal(raw, Fx.ORDERS).getMessage());
    }

    /** A machine is an original source: neither a name nothing declares nor a type of the classpath is one. */
    @Test
    void reportsAFacadeThatIsNoOriginalSource() {
        assertEquals("the machine interface fx.Missing is not declared",
                refusal(machine(), new TypeName("fx.Missing")).getMessage());
        assertEquals("the machine interface " + Machine.class.getName() + " is not an original source declaration",
                refusal(machine(), new TypeName(Machine.class.getName())).getMessage());
    }

    /**
     * Only a type in scope in the package obscures the name of another package there. A member type of a class of the
     * unnamed package, though its canonical name reads like one of the package, and a type of {@code java.lang} that is
     * not public are not in scope, and javac compiles a vocabulary beside them.
     */
    @Test
    void acceptsAPackageThatNoTypeInScopeObscures() {
        TypeName named = new TypeName("AbstractStringBuilder.Orders");
        Map<TypeName, Map<TypeName, String>> machines = Map.of(
                Fx.ORDERS, Map.of(
                        new TypeName("fx"), "public class fx { public static class io {} public static class java {} }",
                        Fx.ORDERS, unobscured(Fx.PACKAGE)),
                named, Map.of(named, unobscured(new PackageName("AbstractStringBuilder"))));
        for (Map.Entry<TypeName, Map<TypeName, String>> machine : machines.entrySet()) {
            TypeName facade = machine.getKey();
            Path root = directory.resolve(facade.value());
            List<Path> files = SourceFiles.write(root, machine.getValue());
            SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(root));
            assertTrue(compilation.success(), () -> compilation.messages().toString());

            try (DeclarationIndex index = DeclarationIndex.open(SourceDeclarations.parse(root, files),
                    SourceFiles.classpath())) {
                assertEquals(facade, MachineHeaders.resolve(index, facade).facade());
            }
        }
    }

    /** A machine {@code Orders} of {@code packageName} over types of the JDK, all written by qualified name. */
    private static String unobscured(PackageName packageName) {
        return """
            package %s;
            @io.github.graphmaquina.annotation.GenerateGraphApi(
                    reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
            public interface Orders extends
                    io.github.graphmaquina.api.Machine<Object, Thread.State, java.time.DayOfWeek> {}
            """.formatted(packageName);
    }

    /** The refusal, with {@code SG601}, of the facade {@code facade} of {@code sources}. */
    private CodegenException refusal(Map<TypeName, String> sources, TypeName facade) {
        List<SourceUnit> units = SourceDeclarations.parse(directory, SourceFiles.write(directory, sources));
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> MachineHeaders.resolve(index, facade));
            assertEquals(DiagnosticCode.SG601, failure.code());
            return failure;
        }
    }

    /** The sources of the machine {@link Fx#ORDERS} over {@link Fx#ORDER}. */
    private static Map<TypeName, String> machine() {
        return machineOver("Order");
    }

    /** The sources of a machine {@code fx.Orders} whose entity type argument is {@code entity}. */
    private static Map<TypeName, String> machineOver(String entity) {
        return new LinkedHashMap<>(Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, FxSources.BASE,
                Fx.ORDERS, "package fx; public interface Orders extends Base<%s, Status, DocTransition> {}"
                        .formatted(entity)));
    }

    /** The machine {@code fx.Orders} whose peers are {@code literals}, named on line 5. */
    private static String peered(String literals) {
        return """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
            @GraphPeers({%s})
            public interface Orders extends Base<Order, Status, DocTransition> {}
            """.formatted(literals);
    }

    @Test
    void resolvesThePackageOfAFacadeWhoseSegmentsAreNotAllLowerCase() {
        TypeName orders = new TypeName("com.Acme.docs.Orders");
        TypeName status = new TypeName("com.Acme.docs.Status");
        TypeName transition = OtherPackages.ACME_TRANSITION;
        Map<TypeName, String> sources = Map.of(
                status, "package com.Acme.docs; public enum Status { NEW, DONE }",
                transition, "package com.Acme.docs; public enum DocTransition { SUBMIT, PUBLISH, ARCHIVE }",
                new TypeName("com.Acme.docs.Order"), "package com.Acme.docs; public class Order {}",
                orders, """
                    package com.Acme.docs;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Orders extends Machine<Order, Status, DocTransition> {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            GraphDescriptor graph = MachineHeaders.resolve(index, orders);
            assertEquals(orders, graph.facade());
            assertEquals(new PackageName("com.Acme.docs"), graph.packageName());
            assertEquals(status, graph.stateType());
            assertEquals(transition, graph.transitionType());
        }
    }

    @Test
    void resolvesAMarkedFacadeWhoseGeneratedImportsAndAnnotationsDoNotExistYet() {
        Map<TypeName, String> sources = Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, FxSources.BASE,
                BILLS, BILLS_SOURCE,
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    import fx.OrdersGraph.Definition;
                    import fx.OrdersGraph.*;
                    import static fx.PaymentActionsRefs.*;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers({Bills.class})
                    @Definition(state = PaymentOrderRefs.Status.class, id = PaymentOrderRefs.Id.class)
                    public interface Orders extends Base<Order, Status, DocTransition> {
                        default void probe() { MissingGeneratedType.run(Authorize.class); }
                    }
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            GraphDescriptor graph = MachineHeaders.resolve(index, Fx.ORDERS);
            assertEquals(Fx.RENDERED_ORDER, graph.entityType());
            assertEquals(Fx.STATUS, graph.stateType());
            assertEquals(Fx.DOC_TRANSITION, graph.transitionType());
            assertEquals(List.of(BILLS), graph.peers());
        }
    }

    @Test
    void resolvesNestedTypesInheritedThroughTheOwnerHierarchy() {
        Map<TypeName, String> sources = Map.of(
                Fx.HOLDER, """
                    package fx;
                    public class Holder {
                        public static class Order {}
                        public enum Status { NEW, DONE }
                        public enum Id { SUBMIT, PUBLISH, ARCHIVE }
                    }
                    """,
                new TypeName("fx.Sub"), "package fx; public class Sub extends Holder {}",
                Fx.BASE, FxSources.BASE,
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Orders extends Base<Sub.Order, Sub.Status, Sub.Id> {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            assertEquals(List.of(Fx.BASE, Fx.HOLDER, HOLDER_ID,
                    HOLDER_ORDER, Fx.HOLDER_STATUS, Fx.ORDERS, new TypeName("fx.Sub")),
                    index.sourceHeaders().stream().map(TypeHeader::canonicalName).sorted().toList());
            GraphDescriptor graph = MachineHeaders.resolve(index, Fx.ORDERS);
            assertEquals(new RenderedType("fx.Holder.Order"), graph.entityType());
            assertEquals(Fx.HOLDER_STATUS, graph.stateType());
            assertEquals(List.of(Fx.NEW, Fx.DONE), graph.states());
            assertEquals(HOLDER_ID, graph.transitionType());
            assertEquals(List.of(Fx.SUBMIT, Fx.PUBLISH, Fx.ARCHIVE), graph.transitions());
        }
    }

    @Test
    void reportsAmbiguousOnDemandImportsInsteadOfChoosingByOrder() {
        Map<TypeName, String> sources = Map.of(
                A_STATUS, "package a; public enum Status { NEW }",
                B_STATUS, "package b; public enum Status { DONE }",
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, FxSources.BASE,
                Fx.ORDERS, """
                    package fx;
                    import a.*;
                    import b.*;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Orders extends Base<Order, Status, DocTransition> {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.ORDERS));
            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("the type Status is ambiguous between a.Status and b.Status", failure.getMessage());
            assertEquals(Fx.ORDERS_PATH, failure.location().orElseThrow().path());
        }
    }

    /**
     * An on-demand import only imports the types it can access (JLS 7.5.2): a package-private type of another
     * package is never offered, so it makes no name ambiguous. A member type of an interface is implicitly
     * public, so an on-demand import of its interface does offer it.
     */
    @Test
    void ignoresTypesAnOnDemandImportCannotAccess() {
        Map<TypeName, String> sources = Map.of(
                A_STATUS, "package a; enum Status { HIDDEN }",
                new TypeName("a.Tools"), "package a; public class Tools {}",
                B_STATUS, "package b; public enum Status { DRAFT, LIVE }",
                new TypeName("c.Api"), "package c; public interface Api { enum Step { GO } }",
                Fx.DOC, FxSources.DOC,
                Fx.DOCS, """
                    package fx;
                    import a.*;
                    import b.*;
                    import c.Api.*;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Docs extends Machine<Doc, Status, Step> {
                        Tools tools();
                    }
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            GraphDescriptor graph = MachineHeaders.resolve(index, Fx.DOCS);
            assertEquals(List.of(Fx.RENDERED_DOC, new RenderedType("b.Status"),
                    new RenderedType("c.Api.Step")), machineArguments(graph));
            assertEquals(machineArgumentsAccordingToJavac(files, Fx.DOCS), machineArguments(graph));
        }
    }

    /** In the unnamed package a sibling's canonical name is its simple name, and it resolves like any sibling. */
    @Test
    void resolvesSiblingsOfTheUnnamedPackage() {
        Map<TypeName, String> sources = Map.of(
                Unnamed.DOC,
                    "public class Doc { public enum Status { DRAFT, LIVE } public enum Step { PUBLISH } }",
                Unnamed.BASE, """
                    import io.github.graphmaquina.api.Machine;
                    public interface Base<E> extends Machine<E, Doc.Status, Doc.Step> {}
                    """,
                Unnamed.PAGES, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Pages extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """,
                Unnamed.DOCS, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers(Pages.class)
                    public interface Docs extends Base<Doc> {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            GraphDescriptor graph = MachineHeaders.resolve(index, Unnamed.DOCS);
            assertEquals(List.of(new RenderedType("Doc"), new RenderedType("Doc.Status"),
                    new RenderedType("Doc.Step")), machineArguments(graph));
            assertEquals(List.of(Unnamed.PAGES), graph.peers());
        }
    }

    @Test
    void keepsMethodTypeVariablesOutOfTheClassSubstitutionEnvironment() {
        Map<TypeName, String> sources = Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, """
                    package fx;
                    import io.github.graphmaquina.api.Machine;
                    public interface Base<T, U extends Enum<U>, V extends Enum<V>> extends Machine<T, U, V> {
                        <T extends Number> T map(T value);
                        T get();
                    }
                    """,
                Fx.ORDERS, FxSources.ORDERS_THROUGH_BASE);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            TypeHeader base = index.find(Fx.BASE).orElseThrow();
            MemberName mapMethod = new MemberName("map");
            TypeHeader.Member map = HeaderMembers.named(base, mapMethod);
            TypeHeader.Member get = HeaderMembers.named(base, new MemberName("get"));
            assertEquals(new TypeUse.Variable(Fx.T,
                    new TypeParameterKey(new TypeParameterKey.OfMethod(Fx.BASE, mapMethod,
                            List.of(new RenderedType("T"))), 0)), map.type());
            assertEquals(List.of(Fx.T), map.typeParameters());
            assertEquals(new TypeUse.Variable(Fx.T,
                    new TypeParameterKey(new TypeParameterKey.OfType(Fx.BASE), 0)), get.type());

            Map<TypeParameterKey, TypeUse> environment =
                    Map.of(new TypeParameterKey(new TypeParameterKey.OfType(Fx.BASE), 0),
                    TypeUse.Declared.of(Jdk.STRING));
            assertEquals(Jdk.RENDERED_STRING, index.substitute(get.type(), environment).render());
            assertEquals(new RenderedType("T"), index.substitute(map.type(), environment).render());

            GraphDescriptor graph = MachineHeaders.resolve(index, Fx.ORDERS);
            assertEquals(Fx.RENDERED_ORDER, graph.entityType());
            assertEquals(Fx.STATUS, graph.stateType());
            assertEquals(Fx.DOC_TRANSITION, graph.transitionType());
        }
    }

    @Test
    void reportsAStateTypeThatIsNotAnEnum() {
        Map<TypeName, String> sources = Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.STATUS, "package fx; public class Status {}",
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDERS, FxSources.ORDERS);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.ORDERS));
            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("the state type fx.Status of fx.Orders is not an enum", failure.getMessage());
            assertEquals(Fx.ORDERS_PATH, failure.location().orElseThrow().path());
        }
    }

    @Test
    void reportsATransitionTypeThatIsNotAnEnum() {
        Map<TypeName, String> sources = Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, "package fx; public class DocTransition {}",
                Fx.ORDERS, FxSources.ORDERS);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.ORDERS));
            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("the transition type fx.DocTransition of fx.Orders is not an enum", failure.getMessage());
            assertEquals(Fx.ORDERS_PATH, failure.location().orElseThrow().path());
        }
    }

    @Test
    void reportsAMachineWhoseStatesAndTransitionsAreTheSameEnum() {
        Map<TypeName, String> sources = Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.STATUS, FxSources.STATUS,
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Orders extends Machine<Order, Status, Status> {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.ORDERS));
            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("the machine fx.Orders uses fx.Status as both its state type and its transition type; "
                    + "states and transitions require distinct enum types", failure.getMessage());
            assertEquals(Fx.ORDERS_PATH, failure.location().orElseThrow().path());
        }
    }

    @Test
    void reportsATransitionTypeNoDeclarationResolves() {
        Map<TypeName, String> sources = Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.STATUS, FxSources.STATUS,
                Fx.ORDERS, FxSources.ORDERS);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.ORDERS));
            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("the transition type DocTransition of fx.Orders is unresolved", failure.getMessage());
            assertEquals(Fx.ORDERS_PATH, failure.location().orElseThrow().path());
        }
    }

    /**
     * A marker that names no enum is the one problem reported, though the policy above it gives its reason as text,
     * which javac would refuse and the generator does not read: the refusal names the machine and what to write, at the
     * marker.
     */
    @Test
    void reportsAMachineThatNamesNoEnumOfRejectionReasons() {
        String policy =
                "@TicketsGraph.StatePolicy(state = Order.Status.OPEN, otherwise = \"an open order goes on\")\n";
        for (String marker : List.of(MARKER, MARKER + "()")) {
            assertRefusedAtTheMarker("the machine shop.Tickets names no enum of rejection reasons:"
                    + " write @GenerateGraphApi(reasons = ...)", tickets(policy + marker));
        }
    }

    @Test
    void reportsAReasonEnumNoDeclarationResolves() {
        assertRefusedAtTheMarker("the reason enum Missing declared by shop.Tickets is unresolved",
                tickets("@GenerateGraphApi(reasons = Missing.class)"));
    }

    /** A record may implement {@code RejectionReason}, but no annotation takes a constant of it. */
    @Test
    void reportsAReasonTypeThatIsNotAnEnum() {
        Map<TypeName, String> sources = tickets("@GenerateGraphApi(reasons = ARecord.class)");
        sources.put(new TypeName("shop.ARecord"), """
                package shop;
                public record ARecord(String text) implements io.github.graphmaquina.api.RejectionReason {}
                """);

        assertRefusedAtTheMarker("the reason enum shop.ARecord declared by shop.Tickets is not an enum", sources);
    }

    /** The vocabulary types its reasons by the enum, so one its package cannot access is refused as a state enum is. */
    @Test
    void refusesAReasonEnumTheVocabularyCannotAccess() {
        Map<TypeName, String> sources = tickets("@GenerateGraphApi(reasons = stock.Shortage.class)");
        sources.put(SHORTAGE,
                "package stock; enum Shortage implements io.github.graphmaquina.api.RejectionReason { SOLD_OUT }");

        assertRefusedAtTheMarker("the reason enum stock.Shortage declared by shop.Tickets is not accessible to the"
                + " vocabulary generated in package shop: stock.Shortage is not public and belongs to package stock",
                sources);
    }

    /**
     * javac reads the marker in the scope that encloses the facade, so an enum the facade nests is named through it, and
     * its simple name alone names nothing. An enum that a dependency declares is read from its class file.
     */
    @Test
    void resolvesAReasonEnumOfTheFacadeAndOneOfADependency() {
        Map<TypeName, String> nesting = tickets("@GenerateGraphApi(reasons = Tickets.Refusal.class)");
        nesting.put(TICKETS, nesting.get(TICKETS).replace("Order.Step> {}", """
                Order.Step> {
                    enum Refusal implements io.github.graphmaquina.api.RejectionReason { CLOSED }
                }"""));
        assertEquals(Map.of(TICKETS, new TypeName("shop.Tickets.Refusal")),
                reasonTypes(nesting, SourceFiles.classpath()));
        nesting.put(TICKETS, nesting.get(TICKETS).replace("Tickets.Refusal.class", "Refusal.class"));
        assertRefusedAtTheMarker("the reason enum Refusal declared by shop.Tickets is unresolved", nesting);

        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(SourceFiles.compileToJar(directory.resolve("library"), Map.of(SHORTAGE, """
                package stock;
                public enum Shortage implements io.github.graphmaquina.api.RejectionReason { SOLD_OUT }
                """)));
        assertEquals(Map.of(TICKETS, SHORTAGE),
                reasonTypes(tickets("@GenerateGraphApi(reasons = stock.Shortage.class)"), classpath));
    }

    @Test
    void resolvesOneReasonEnumForTheTwoMachinesThatNameIt() {
        TypeName returns = new TypeName("shop.Returns");
        Map<TypeName, String> sources = tickets("@GenerateGraphApi(reasons = Refusal.class)");
        sources.put(returns, sources.get(TICKETS).replace("interface Tickets", "interface Returns"));
        TypeName shared = new TypeName("shop.Refusal");
        sources.put(shared,
                "package shop; enum Refusal implements io.github.graphmaquina.api.RejectionReason { CLOSED }");

        assertEquals(Map.of(TICKETS, shared, returns, shared), reasonTypes(sources, SourceFiles.classpath()));
    }

    /** The reason enum of each machine of {@code sources}, read against {@code classpath}. */
    private Map<TypeName, TypeName> reasonTypes(Map<TypeName, String> sources, List<Path> classpath) {
        Path root = Folder.SRC.in(directory);
        SourceFiles.write(root, sources);
        return Bootstrap.read(Requests.of(directory, List.of(root), classpath, Requests.COMPILATION)).reasonTypes();
    }

    /**
     * The machine {@link #TICKETS} over {@link #ORDER_WITH_ENUMS}, annotated with {@code annotations}, the marker
     * among them. Another annotation stands above them, so that the marker is not on the line where the declaration
     * starts.
     */
    private static Map<TypeName, String> tickets(String annotations) {
        return new LinkedHashMap<>(Map.of(
                Shop.ORDER, ORDER_WITH_ENUMS,
                TICKETS, """
                    package shop;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @Deprecated
                    %s
                    public interface Tickets extends Machine<Order, Order.Status, Order.Step> {}
                    """.formatted(annotations)));
    }

    /** Asserts that {@link #TICKETS} of {@code sources} is refused with {@code message}, at the line of its marker. */
    private void assertRefusedAtTheMarker(String message, Map<TypeName, String> sources) {
        CodegenException failure = refusal(sources, TICKETS);
        assertEquals(message, failure.getMessage());
        assertEquals(new SourcePath("shop/Tickets.java"), failure.location().orElseThrow().path());
        long above = sources.get(TICKETS).lines().takeWhile((String line) -> !line.startsWith(MARKER)).count();
        assertEquals(above + 1, failure.location().orElseThrow().line());
    }

    /**
     * The vocabulary names its machine by a class literal, and the raw literal of a generic facade is not a
     * {@code Class<? extends Machine<?, ?, ?>>}: such a facade is refused before anything is generated for it.
     */
    @Test
    void reportsAFacadeThatDeclaresTypeParameters() {
        Map<TypeName, String> sources = Map.of(
                Fx.DOC, FxSources.DOC_WITH_ENUMS,
                Fx.DOCS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Docs<X, Y> extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.DOCS));
            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("the machine fx.Docs declares the type parameters <X, Y>; a @GenerateGraphApi machine "
                    + "cannot be generic", failure.getMessage());
            assertEquals(Fx.DOCS_PATH, failure.location().orElseThrow().path());
        }
    }

    /**
     * A machine {@code facade} of the body {@code source} of {@code fx.Shop}, whose vocabulary cannot name what
     * {@code unnamedText} says because {@code hidden} is private.
     */
    private record Inaccessible(TypeName facade, String unnamedText, TypeName hidden, String source) {
    }

    /** A machine over a private state enum, one over a private transition enum, and one a private class nests. */
    private static List<Inaccessible> machinesAVocabularyCannotName() {
        TypeName flow = new TypeName("fx.Shop.Flow");
        return List.of(
                new Inaccessible(flow, "the state type fx.Shop.Phase of fx.Shop.Flow",
                        new TypeName("fx.Shop.Phase"), """
                    public class Shop {
                        private enum Phase { OPEN, CLOSED }
                        enum Step { CLOSE }
                        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                        interface Flow extends Machine<Doc, Phase, Step> {}
                    }
                    """),
                new Inaccessible(flow, "the transition type fx.Shop.Step of fx.Shop.Flow",
                        new TypeName("fx.Shop.Step"), """
                    public class Shop {
                        enum Phase { OPEN, CLOSED }
                        private enum Step { CLOSE }
                        @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                        interface Flow extends Machine<Doc, Phase, Step> {}
                    }
                    """),
                new Inaccessible(new TypeName("fx.Shop.Hidden.Flow"), "the machine interface fx.Shop.Hidden.Flow",
                        new TypeName("fx.Shop.Hidden"), """
                    public class Shop {
                        enum Phase { OPEN, CLOSED }
                        enum Step { CLOSE }
                        private static class Hidden {
                            @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                            interface Flow extends Machine<Doc, Phase, Step> {}
                        }
                    }
                    """));
    }

    /**
     * The vocabulary is a top-level type of the facade's package that names the facade and both of its enums,
     * so a facade or an enum that is private, or nested in a private type, is refused at the facade.
     */
    @Test
    void refusesAMachineWhoseVocabularyCannotNameItsFacadeOrItsEnums() {
        List<Inaccessible> cases = machinesAVocabularyCannotName();
        for (Inaccessible shop : cases) {
            Path project = directory.resolve(String.valueOf(cases.indexOf(shop)));
            List<Path> files = SourceFiles.write(project, Map.of(
                    Fx.DOC, FxSources.DOC,
                    Fx.SHOP, """
                        package fx;
                        import io.github.graphmaquina.annotation.GenerateGraphApi;
                        import io.github.graphmaquina.api.Machine;
                        """ + shop.source()));
            List<SourceUnit> units = SourceDeclarations.parse(project, files);
            try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
                CodegenException failure =
                        assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, shop.facade()));
                assertEquals(DiagnosticCode.SG601, failure.code());
                assertEquals(shop.unnamedText() + " is not accessible to the vocabulary generated in package fx: "
                        + shop.hidden() + " is private", failure.getMessage());
                assertEquals(new SourcePath("fx/Shop.java"), failure.location().orElseThrow().path());
            }
        }
    }

    /**
     * The vocabulary of a pair is generated in the owner's package and names the peer's state enum, so a
     * peer whose state enum is not public, in a package of its own, is refused at the owner.
     */
    @Test
    void refusesAPeerWhoseStateTypeTheOwnersPackageCannotName() {
        Path sources = Folder.SRC.in(directory);
        SourceFiles.write(sources, Map.of(
                Shop.ORDER, ORDER_WITH_ENUMS,
                Shop.ORDERS, """
                    package shop;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers(stock.Stocks.class)
                    public interface Orders extends Machine<Order, Order.Status, Order.Step> {}
                    """,
                new TypeName("stock.Move"), "package stock; public enum Move { SELL }",
                new TypeName("stock.Stock"), "package stock; public class Stock {}",
                new TypeName("stock.StockState"), "package stock; enum StockState { IN_STOCK, SOLD_OUT }",
                new TypeName("stock.Stocks"), """
                    package stock;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Stocks extends Machine<Stock, StockState, Move> {}
                    """));

        CodegenException failure = assertThrows(CodegenException.class, () -> Bootstrap.inspect(
                Requests.of(directory, sources, new CompilationId("shop:main"))));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals("the peer machine stock.Stocks declared by shop.Orders cannot be named from package shop,"
                + " where its pair vocabulary is generated: stock.StockState is not public and belongs to package"
                + " stock", failure.getMessage());
        assertEquals(new SourcePath("src/shop/Orders.java"), failure.location().orElseThrow().path());
    }

    /**
     * A {@code type} of the package {@code fx} that hides the package {@code name} starts with from the vocabulary of
     * {@link Fx#DOCS}, whose source imports the reason enum {@code reasons}, has {@code imports} and spells its state
     * enum {@code state}.
     */
    private record Obscurer(TypeName type, SpelledName name, TypeName reasons, String imports, SpelledName state) {
    }

    /**
     * Inside the vocabulary, a type of its package named like the first segment of a qualified name obscures the
     * package of that name (JLS 6.4.2), so the name would mean a member of that type. That is refused at the
     * facade, naming the type, for each package the vocabulary names: StateGraph's {@code io} package, the JDK's
     * {@code java} package, the package of an enum, its reason enum included, and the facade's own package.
     */
    @Test
    void refusesAMachineWhosePackageObscuresAPackageItsVocabularyNames() {
        SpelledName nested = new SpelledName("Doc.Status");
        TypeName refusal = TypeName.of(Refusal.class);
        TypeName ofAnotherPackage = new TypeName("stock.Refusal");
        List<Obscurer> cases = List.of(
                new Obscurer(Fx.NAMED_IO, OtherPackages.GRAPHMAQUINA, refusal, "", nested),
                new Obscurer(Fx.NAMED_JAVA, new SpelledName("java.lang"), refusal, "", nested),
                new Obscurer(Fx.NAMED_SHOP, SpelledName.of(Shop.STATUS), refusal, "import shop.Status;\n",
                        new SpelledName("Status")),
                new Obscurer(new TypeName("fx.stock"), SpelledName.of(ofAnotherPackage), ofAnotherPackage, "", nested),
                new Obscurer(Fx.NAMED_FX, SpelledName.of(Fx.DOCS), refusal, "", nested));
        for (Obscurer obscured : cases) {
            Path project = directory.resolve(obscured.type().value());
            List<Path> files = SourceFiles.write(project, Map.of(
                    obscured.type(), FxSources.emptyClass(obscured.type()),
                    Shop.STATUS, "package shop; public enum Status { DRAFT, LIVE }",
                    ofAnotherPackage, "package stock; public enum Refusal { SOLD_OUT }",
                    Fx.DOC, FxSources.DOC_WITH_ENUMS,
                    Fx.DOCS, "package fx;\n" + obscured.imports() + """
                        import io.github.graphmaquina.annotation.GenerateGraphApi;
                        import io.github.graphmaquina.api.Machine;
                        import %s;
                        @GenerateGraphApi(reasons = Refusal.class)
                        public interface Docs extends Machine<Doc, %s, Doc.Step> {}
                        """.formatted(obscured.reasons(), obscured.state())));
            List<SourceUnit> units = SourceDeclarations.parse(project, files);
            try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
                CodegenException failure =
                        assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.DOCS));
                assertEquals(DiagnosticCode.SG603, failure.code(), obscured.type()::value);
                assertEquals("the vocabulary generated for the machine fx.Docs in package fx cannot name "
                        + obscured.name() + ": the type " + obscured.type() + " obscures the package "
                        + obscured.type().simpleName() + " there", failure.getMessage());
                assertEquals(Fx.DOCS_PATH, failure.location().orElseThrow().path());
            }
        }
    }

    /**
     * Every compilation unit imports the public types of {@code java.lang} on demand, so inside the vocabulary a
     * package named like one of them is obscured by it too (JLS 6.4.2): an enum of package {@code String} is
     * refused at the facade, naming {@code java.lang.String}.
     */
    @Test
    void refusesAMachineWhoseEnumPackageIsNamedLikeAJavaLangType() {
        List<Path> files = SourceFiles.write(directory, Map.of(
                new TypeName("String.Doc"),
                    "package String; public class Doc { public enum Status { DRAFT } public enum Step { GO } }",
                Fx.DOCS, """
                    package fx;
                    import String.Doc;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Docs extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """));
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.DOCS));
            assertEquals(DiagnosticCode.SG603, failure.code());
            assertEquals("the vocabulary generated for the machine fx.Docs in package fx cannot name String.Doc.Status:"
                    + " the type java.lang.String obscures the package String there", failure.getMessage());
            assertEquals(Fx.DOCS_PATH, failure.location().orElseThrow().path());
        }
    }

    /**
     * The vocabulary of a pair is generated in the owner's package and names the peer machine and its state
     * enum there, so a type of the owner's package named like the peer's package is refused at the owner, naming it.
     */
    @Test
    void refusesAPeerWhosePackageTheOwnersPackageObscures() {
        Path sources = Folder.SRC.in(directory);
        SourceFiles.write(sources, Map.of(
                Shop.ORDER, ORDER_WITH_ENUMS,
                Shop.ORDERS, """
                    package shop;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Orders extends Machine<Order, Order.Status, Order.Step> {}
                    """,
                Fx.NAMED_SHOP, FxSources.emptyClass(Fx.NAMED_SHOP),
                Fx.DOC, FxSources.DOC_WITH_ENUMS,
                Fx.DOCS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    import io.github.graphmaquina.api.Machine;
                    import shop.Orders;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers(Orders.class)
                    public interface Docs extends Machine<Doc, Doc.Status, Doc.Step> {}
                    """));

        CodegenException failure = assertThrows(CodegenException.class, () -> Bootstrap.inspect(
                Requests.of(directory, sources, new CompilationId("fx:main"))));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the pair vocabulary generated for the machine fx.Docs over shop.Orders in package fx cannot"
                + " name shop.Orders: the type fx.shop obscures the package shop there", failure.getMessage());
        assertEquals(new SourcePath("src/fx/Docs.java"), failure.location().orElseThrow().path());
    }

    @Test
    void reportsAFacadeThatDoesNotSpecializeMachine() {
        Map<TypeName, String> sources = Map.of(
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Orders {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> MachineHeaders.resolve(index, Fx.ORDERS));
            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("fx.Orders does not extend io.github.graphmaquina.api.Machine", failure.getMessage());
        }
    }

    @Test
    void agreesWithJavacDirectSupertypesOnTheSameCompilableFixture() {
        Map<TypeName, String> sources = Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, FxSources.BASE,
                Fx.ORDERS, FxSources.ORDERS_THROUGH_BASE);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            GraphDescriptor graph = MachineHeaders.resolve(index, Fx.ORDERS);
            assertEquals(machineArgumentsAccordingToJavac(files, Fx.ORDERS), machineArguments(graph));
        }
    }

    /**
     * A header is spelled in the scope that encloses its declaration (JLS 6.3): the member types the declaration
     * declares or inherits are not visible in its extends clause, so neither shadows the package's own enum.
     */
    @Test
    void resolvesTheSupertypesOfAFacadeWithoutTheMemberTypesItDeclaresOrInherits() {
        Map<TypeName, String> sources = Map.of(
                Fx.STATUS, FxSources.STATUS_OF_A_DRAFT,
                STEP, STEP_SOURCE,
                Fx.DOC, FxSources.DOC,
                Fx.BASE, "package fx; public interface Base { enum Status { INHERITED } }",
                Fx.DOCS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Docs extends Machine<Doc, Status, Step> {
                        enum Status { ARCHIVED }
                    }
                    """,
                Fx.PAGES, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Pages extends Base, Machine<Doc, Status, Step> {}
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            for (TypeName facade : List.of(Fx.DOCS, Fx.PAGES)) {
                GraphDescriptor graph = MachineHeaders.resolve(index, facade);
                assertEquals(List.of(Fx.RENDERED_DOC, new RenderedType("fx.Status"),
                        new RenderedType("fx.Step")), machineArguments(graph), facade::value);
                assertEquals(List.of(Fx.DRAFT, new StateName("LIVE")), graph.states(), facade::value);
                assertEquals(machineArgumentsAccordingToJavac(files, facade), machineArguments(graph), facade::value);
            }
        }
    }

    /** The peers of a facade are named by its own annotation, which javac also resolves in the enclosing scope. */
    @Test
    void resolvesThePeersOfAFacadeWithoutTheMemberTypesItDeclares() {
        Map<TypeName, String> sources = Map.of(
                Fx.STATUS, FxSources.STATUS_OF_A_DRAFT,
                STEP, STEP_SOURCE,
                Fx.DOC, FxSources.DOC,
                Fx.PAGES, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Pages extends Machine<Doc, Status, Step> {}
                    """,
                Fx.DOCS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.annotation.GraphPeers;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    @GraphPeers(Pages.class)
                    public interface Docs extends Machine<Doc, Status, Step> {
                        interface Pages {}
                    }
                    """);
        List<Path> files = SourceFiles.write(directory, sources);
        List<SourceUnit> units = SourceDeclarations.parse(directory, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            assertEquals(List.of(Fx.PAGES),
                    MachineHeaders.resolve(index, Fx.DOCS).peers());
        }
    }

    /** The arguments {@code graph} says its facade passes to {@code Machine}. */
    private static List<RenderedType> machineArguments(GraphDescriptor graph) {
        return List.of(graph.entityType(), RenderedType.of(graph.stateType()), RenderedType.of(graph.transitionType()));
    }

    /** Compiles the same fixture for real and reads the {@code Machine} specialization javac itself computes. */
    @SneakyThrows
    private List<RenderedType> machineArgumentsAccordingToJavac(List<Path> files, TypeName facade) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            fileManager.setLocationFromPaths(StandardLocation.CLASS_PATH, SourceFiles.classpath());
            fileManager.setLocationFromPaths(StandardLocation.CLASS_OUTPUT,
                    List.of(Files.createDirectories(directory.resolve("oracle-classes"))));
            JavacTask task = (JavacTask) compiler.getTask(null, fileManager, diagnostics,
                    JavacOption.line(List.of(JavacOption.NO_PROCESSING, JavacOption.release(21))), null,
                    fileManager.getJavaFileObjectsFromPaths(files));
            task.analyze();
            assertEquals(List.of(), diagnostics.getDiagnostics().stream()
                    .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                    .map(Object::toString)
                    .toList());
            Elements elements = task.getElements();
            Types types = task.getTypes();
            return machineArguments(types, elements.getTypeElement(facade.value()).asType());
        }
    }

    /** The type arguments of the {@code Machine} among the supertypes of {@code facade}, breadth first. */
    private static List<RenderedType> machineArguments(Types types, TypeMirror facade) {
        Deque<TypeMirror> pending = new ArrayDeque<>();
        pending.add(facade);
        while (!pending.isEmpty()) {
            TypeMirror current = pending.removeFirst();
            if (current instanceof DeclaredType declared
                    && ((TypeElement) declared.asElement()).getQualifiedName()
                            .contentEquals(Machine.class.getName())) {
                List<RenderedType> arguments = new ArrayList<>();
                for (TypeMirror argument : declared.getTypeArguments()) {
                    arguments.add(new RenderedType(argument.toString()));
                }
                return List.copyOf(arguments);
            }
            pending.addAll(types.directSupertypes(current));
        }
        throw new IllegalStateException("javac found no Machine supertype");
    }
}
