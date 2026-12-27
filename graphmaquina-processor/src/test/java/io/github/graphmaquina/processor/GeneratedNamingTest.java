package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.Test;

/**
 * The names the processor gives what it generates, and the ones it refuses. A facade or a set named with
 * underscores, such as {@code _Docs}, gets a companion named from its PascalCase form, {@code DocsRuntime}, and the
 * interface the author wrote is left as it is; an interface whose name normalizes to nothing, the second of two
 * interfaces that normalize to one companion and an interface whose companion name a type already has are
 * refused, which withholds only what depends on that interface, while every declaration of the round is still
 * checked. Each refusal is {@code SG603}, but {@code SG602} when the type that has the companion's name is the
 * processor's own output of a previous compilation, which nothing retired. In the unnamed package the companions
 * live there too, and a qualified name of one of its types starts with a type, never with a package. A type name
 * that decapitalizes to a keyword still names a legal parameter.
 */
class GeneratedNamingTest {

    private static final TypeName UNDERSCORE_LIBRARY = new TypeName("fx._Library");
    private static final TypeName HOSTS = new TypeName("Hosts");
    private static final TypeName SHOP_RUNTIME = new TypeName("ShopRuntime");

    /** The class of the markers of {@link #UNNAMED_HOSTS}. */
    private static final SimpleName HOSTS_PAYMENTS_REFS = new SimpleName("HostsPaymentsRefs");

    /** A written class that has the name of the companion of {@code fx.Pages}. */
    private static final String WRITTEN_PAGES_RUNTIME = "package fx;\npublic final class PagesRuntime { }\n";

    /** {@code Hosts.Payments}, a host of the unnamed package whose instance action {@code charge} pays an order. */
    private static final String UNNAMED_HOSTS = """
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.TransitionContext;
            public final class Hosts {
                public static final class Payments {
                    @GraphAction public ActionOutcome charge(TransitionContext<Order, OrderStatus, OrderTransition> \
            context) {
                        return ActionOutcome.ok();
                    }
                }
            }
            """;

    /** The parameters of the operation that pays an order of the unnamed package. */
    @RequiredArgsConstructor
    private enum PayParameters {

        ORDER("Order order"),
        ORDER_AND_PAYMENT("Order order, Payment payment");

        private final String declared;
    }

    @Test
    void machineAndSetNamesNormalizeWithoutChangingTheirHandwrittenInterfaces() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(new TypeName("fx._Docs"), sources.remove(FxTypes.DOCS)
                .replace("interface Docs ", "interface _Docs "));
        sources.put(UNDERSCORE_LIBRARY,
                libraryNamed(UNDERSCORE_LIBRARY.simpleName()).replace("Docs docs()", "_Docs docs()"));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME).contains("implements _Docs"));
        assertTrue(result.generated(FxTypes.LIBRARY_RUNTIME).contains("implements _Library"));
        assertFalse(result.hasGenerated(new TypeName("fx._Docs_")));
    }

    /**
     * Two sets whose names normalize to one companion cannot share it silently. javac hands the declarations of a
     * round over in the order of their sources, which the harness sorts, so {@code fx.Library} claims the name
     * first: its companion is written, and {@code fx._Library} is refused where it is declared, naming both.
     */
    @Test
    void normalizedSetsCannotSilentlyShareOneRuntime() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(UNDERSCORE_LIBRARY, libraryNamed(UNDERSCORE_LIBRARY.simpleName()));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertFalse(result.success(), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG603
                + "] the generated runtime fx.LibraryRuntime is claimed by both fx.Library and"
                + " fx._Library"), result.errors(), result.describe());
        Diagnostic<? extends JavaFileObject> refusal = result.diagnostics().stream()
                .filter((Diagnostic<? extends JavaFileObject> diagnostic) ->
                        diagnostic.getKind() == Diagnostic.Kind.ERROR)
                .findFirst().orElseThrow();
        assertTrue(refusal.getSource().getName().endsWith("_Library.java"), refusal.getSource().getName());
        String companion = result.generated(FxTypes.LIBRARY_RUNTIME);
        assertTrue(companion.contains("public final class LibraryRuntime implements Library"), companion);
    }

    /**
     * A companion name a written class already has is refused to the first set that claims it. The second is told only
     * that the first claims it: it would not get the name without that class either.
     */
    @Test
    void aNameTwoSetsClaimIsReportedAsTakenOnlyToTheFirst() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(UNDERSCORE_LIBRARY, libraryNamed(UNDERSCORE_LIBRARY.simpleName()));
        sources.put(FxTypes.LIBRARY_RUNTIME, "package fx;\npublic final class LibraryRuntime { }\n");

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG603 + "] the generated runtime fx.LibraryRuntime for fx.Library"
                + " conflicts with existing type fx.LibraryRuntime", "[" + DiagnosticCode.SG603
                + "] the generated runtime fx.LibraryRuntime is claimed by both fx.Library and fx._Library"),
                result.errors(), result.describe());
    }

    /**
     * Two sets whose companions differ only in case, {@code LibraryRuntime} and {@code LIBRARYRuntime}, would have one
     * companion file, and one class file, on a volume that does not tell names apart by case, where javac writes the
     * second companion over the first. There the second set is refused, naming both, and the first keeps its
     * companion. Its interface is declared in a file of another name, as two such interfaces of one package must be
     * on such a volume.
     */
    @Test
    void setsWhoseRuntimesDifferOnlyInCaseAreRefusedOnACaseInsensitiveVolume() throws IOException {
        assumeTrue(caseInsensitiveTemporaryVolume(), "only a case-insensitive volume holds two such files as one");
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(new TypeName("fx.Sets"), """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                final class Sets { }
                @StateGraphs interface LIBRARY extends Machines { Docs docs(); }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG603
                + "] the generated runtimes fx.LibraryRuntime of fx.Library and fx.LIBRARYRuntime of"
                + " fx.LIBRARY differ only in case, and the volume of the generated sources "
                + result.output().toRealPath() + " does not tell their files apart"), result.errors(),
                result.describe());
        String companion = result.generated(FxTypes.LIBRARY_RUNTIME);
        assertTrue(companion.contains("public final class LibraryRuntime implements Library"), companion);
    }

    /** The set refused there for the case of its companion's name is not refused again for a class of that name. */
    @Test
    void aSetRefusedForTheCaseOfItsRuntimeIsNotRefusedForAnExistingTypeToo() throws IOException {
        assumeTrue(caseInsensitiveTemporaryVolume(), "only a case-insensitive volume holds two such files as one");
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(new TypeName("fx.Sets"), """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                final class Sets { }
                final class LIBRARYRuntime { }
                @StateGraphs interface LIBRARY extends Machines { Docs docs(); }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.errors().get(0).startsWith("[" + DiagnosticCode.SG603
                + "] the generated runtimes fx.LibraryRuntime of fx.Library and fx.LIBRARYRuntime of fx.LIBRARY differ"
                + " only in case"), result.describe());
    }

    /** On a volume that tells names apart by case, the same two sets each get their own companion. */
    @Test
    void setsWhoseRuntimesDifferOnlyInCaseBothCompileOnACaseSensitiveVolume() throws IOException {
        assumeFalse(caseInsensitiveTemporaryVolume(), "only a case-sensitive volume tells both names apart");
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(new TypeName("fx.LIBRARY"), libraryNamed(new SimpleName("LIBRARY")));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        assertEquals("fx.LibraryRuntime", result.load(FxTypes.LIBRARY_RUNTIME).getName());
        assertEquals("fx.LIBRARYRuntime", result.load(new TypeName("fx.LIBRARYRuntime")).getName());
    }

    @Test
    void handwrittenRuntimeNameIsReportedAsCollision() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS_RUNTIME, "package fx; public class DocsRuntime {}");
        Compilation.Result result = Compilation.compileTyped(sources);
        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG603), result.describe());
        assertTrue(result.describe().contains("fx.DocsRuntime"), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME));
    }

    /**
     * A refused companion name withholds only what depends on it, here that companion alone: the round reports that
     * refusal, {@code SG603}, and a machine and a set with problems of their own, {@code SG103} and {@code SG510},
     * each once and nothing else.
     */
    @Test
    void aRefusedRuntimeNameDoesNotHideTheOtherProblemsOfItsRound() {
        Map<TypeName, String> sources = Fixtures.withPages(
                Fixtures.DOCS_HEADER_WITH_A_BLANK_REASON, Fixtures.DOCS_BODY);
        sources.put(FxTypes.PAGES_RUNTIME, WRITTEN_PAGES_RUNTIME);
        sources.put(FxTypes.SHELF, """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                @StateGraphs
                public interface Shelf extends Machines {
                    String label();
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG603), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG103), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG510), result.describe());
        assertEquals(3, result.errors().size(), result.describe());
    }

    /**
     * A refused companion name withholds only what depends on it: that companion, and the companion of a set that
     * holds its machine and would build it with it. A machine that watches the refused one names its types, never
     * its companion, so it is generated like every other companion of the round.
     */
    @Test
    void aRefusedRuntimeNameWithholdsOnlyWhatDependsOnIt() {
        Map<TypeName, String> sources = Fixtures.withLibrary(Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH),
                Fixtures.DOCS_BODY, Fixtures.LIBRARY);
        sources.put(FxTypes.PAGES_RUNTIME, WRITTEN_PAGES_RUNTIME);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG603
                + "] the generated runtime fx.PagesRuntime for fx.Pages conflicts with existing type"
                + " fx.PagesRuntime"), result.errors(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
    }

    /** The machine whose companion name is refused is still checked, so its other problems are reported with it. */
    @Test
    void aMachineWhoseRuntimeNameIsRefusedIsStillChecked() {
        Map<TypeName, String> sources = Fixtures.withPages(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY);
        sources.put(FxTypes.PAGES, Fixtures.PAGES_WITH_A_BLANK_REASON);
        sources.put(FxTypes.PAGES_RUNTIME, WRITTEN_PAGES_RUNTIME);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG603), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG103), result.describe());
        assertEquals(2, result.errors().size(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    /**
     * So is a set whose companion name is refused, even one whose name has no PascalCase form at all: an accessor
     * whose signature is the static {@code builder()} its companion would declare is reported beside the name.
     */
    @Test
    void aSetWhoseRuntimeNameIsRefusedIsStillChecked() {
        Map<TypeName, String> sources = Fixtures.withPages(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY);
        sources.put(new TypeName("fx.__"), """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                @StateGraphs
                public interface __ extends Machines {
                    Pages builder();
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG603), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG510), result.describe());
        assertTrue(result.errors().stream().anyMatch((String error) -> error.contains(
                "[" + DiagnosticCode.SG510 + "] builder() is the static builder() the companion of __ declares")),
                result.describe());
        assertEquals(2, result.errors().size(), result.describe());
    }

    /**
     * The generator supports a machine in the unnamed package, so its companions live there too: a source of
     * the unnamed package declares no package at all, and its types are named without a qualifier.
     */
    @Test
    void aMachineAndASetInTheUnnamedPackageCompileAndRun() throws Exception {
        Map<TypeName, String> sources = unnamedDomain();
        sources.put(UnnamedTypes.ORDERS, """
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                @GenerateGraphApi
                @OrdersGraph.Definition(initial = OrderStatus.NEW, terminals = OrderStatus.PAID,
                    state = OrderRefs.Status.class, id = OrderRefs.Id.class)
                @OrdersGraph.StatePolicy(state = OrderStatus.NEW, otherwise = "a new order is paid")
                public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                    @OrdersGraph.Transition(id = OrderTransition.PAY, from = OrderStatus.NEW, to = OrderStatus.PAID)
                    Outcome<Order, OrderStatus, OrderTransition> pay(Order order);
                }
                """);
        sources.put(new TypeName("Shop"), """
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                @StateGraphs public interface Shop extends Machines { Orders orders(); }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        assertFalse(result.generated(UnnamedTypes.ORDERS_RUNTIME).contains("package "),
                result.generated(UnnamedTypes.ORDERS_RUNTIME));
        assertFalse(result.generated(SHOP_RUNTIME).contains("package "),
                result.generated(SHOP_RUNTIME));
        Object builder = result.load(SHOP_RUNTIME).getMethod(CompanionMembers.BUILDER.value()).invoke(null);
        try (io.github.graphmaquina.api.Machines shop =
                (io.github.graphmaquina.api.Machines) builder.getClass()
                        .getMethod(CompanionMembers.BUILD.value()).invoke(builder)) {
            Object orders = shop.getClass().getMethod("orders").invoke(shop);
            Object order = result.load(UnnamedTypes.ORDER).getConstructor().newInstance();
            orders.getClass().getMethod("pay", result.load(UnnamedTypes.ORDER)).invoke(orders, order);
            assertEquals(new StateName("PAID"), Fixtures.state(order, Fixtures.STATUS));
        }
    }

    /**
     * The names the companions give their parameters come from type names, and an everyday type name can
     * decapitalize to a keyword: an entity {@code Case}, an action host {@code Default}, a peer entity
     * {@code Interface}. Each one still gets a legal name of its own.
     */
    @Test
    void typeNamesThatDecapitalizeToKeywordsStillNameLegalParameters() {
        Compilation.Result result = Compilation.compileTyped(keywordNamedDomain());

        assertTrue(result.success(), result.describe());
        String cases = result.generated(new TypeName("fx.CasesRuntime"));
        assertTrue(cases.contains(
                "public static GraphDefinition<Case, CaseStatus, CaseTransition> graph(Default default2)"), cases);
        assertTrue(cases.contains("reevaluate(Case caseEntity)"), cases);
        assertTrue(cases.contains("(Interface interface2) -> interface2.owner()"), cases);
    }

    /**
     * A watching machine whose entity, action host and peer entity are named {@code Case}, {@code Default} and
     * {@code Interface}, and a set holding both machines.
     */
    private static Map<TypeName, String> keywordNamedDomain() {
        Map<TypeName, String> sources = new java.util.LinkedHashMap<>();
        putKeywordEntities(sources);
        sources.put(new TypeName("fx.Default"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphCondition;
                import io.github.graphmaquina.annotation.GraphHook;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.PeerView;
                import io.github.graphmaquina.api.TransitionContext;
                import java.util.Collection;
                public final class Default {
                    @GraphAction public ActionOutcome close(TransitionContext<Case, CaseStatus, CaseTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                    @GraphHook public void closed(Case closed) { }
                    @GraphCondition public boolean done(Case owner, Collection<? extends Interface> parts,
                            PeerView<Interface, InterfaceStatus, InterfaceTransition> view) {
                        return view.allIn(parts, InterfaceStatus.DONE);
                    }
                }
                """);
        putKeywordMachines(sources);
        return sources;
    }

    /** The states and the entities of {@link #keywordNamedDomain()}: {@code Case} owning parts, {@code Interface}. */
    private static void putKeywordEntities(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.CaseStatus"), "package fx;\npublic enum CaseStatus { OPEN, CLOSED }\n");
        sources.put(new TypeName("fx.CaseTransition"), "package fx;\npublic enum CaseTransition { CLOSE }\n");
        sources.put(new TypeName("fx.InterfaceStatus"), "package fx;\npublic enum InterfaceStatus { OPEN, DONE }\n");
        sources.put(new TypeName("fx.InterfaceTransition"),
                "package fx;\npublic enum InterfaceTransition { FINISH }\n");
        sources.put(new TypeName("fx.Case"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.ArrayList;
                import java.util.List;
                public final class Case {
                    @GraphProperty private CaseStatus status = CaseStatus.OPEN;
                    private final List<Interface> parts = new ArrayList<>();
                    @GraphProperty public String id() { return "case"; }
                    public CaseStatus status() { return status; }
                    public void status(CaseStatus value) { status = value; }
                    @GraphProperty public List<Interface> parts() { return parts; }
                }
                """);
        sources.put(new TypeName("fx.Interface"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;
                public final class Interface {
                    @GraphProperty private InterfaceStatus status = InterfaceStatus.OPEN;
                    @GraphProperty public String id() { return "interface"; }
                    public InterfaceStatus status() { return status; }
                    public void status(InterfaceStatus value) { status = value; }
                    @GraphProperty public Optional<Case> owner() { return Optional.empty(); }
                }
                """);
    }

    /** The machine of the interfaces, the watching machine of the cases, and the set holding both. */
    private static void putKeywordMachines(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.Interfaces"), """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                @GenerateGraphApi
                @InterfacesGraph.Definition(initial = InterfaceStatus.OPEN, terminals = InterfaceStatus.DONE,
                    state = InterfaceRefs.Status.class, id = InterfaceRefs.Id.class)
                @InterfacesGraph.StatePolicy(state = InterfaceStatus.OPEN, otherwise = "an interface is finished")
                public interface Interfaces extends Machine<Interface, InterfaceStatus, InterfaceTransition> {
                    @InterfacesGraph.Transition(id = InterfaceTransition.FINISH, from = InterfaceStatus.OPEN, \
                to = InterfaceStatus.DONE)
                    Outcome<Interface, InterfaceStatus, InterfaceTransition> finish(Interface part);
                }
                """);
        sources.put(new TypeName("fx.Cases"), """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.annotation.GraphPeers;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                @GenerateGraphApi
                @GraphPeers(Interfaces.class)
                @CasesGraph.Definition(initial = CaseStatus.OPEN, terminals = CaseStatus.CLOSED,
                    state = CaseRefs.Status.class, id = CaseRefs.Id.class, afterCommit = DefaultRefs.Closed.class)
                @CasesGraph.StatePolicy(state = CaseStatus.OPEN, otherwise = "an open case is closed")
                @CasesInterfaces.Watch(state = CaseStatus.OPEN, peers = CaseRefs.Parts.class, \
                owner = InterfaceRefs.Owner.class,
                    rules = @CasesInterfaces.When(condition = DefaultRefs.Done.class, \
                transition = CaseTransition.CLOSE))
                public interface Cases extends Machine<Case, CaseStatus, CaseTransition> {
                    @CasesGraph.Transition(id = CaseTransition.CLOSE, from = CaseStatus.OPEN, to = CaseStatus.CLOSED,
                        action = DefaultRefs.Close.class)
                    Outcome<Case, CaseStatus, CaseTransition> close(Case legalCase);
                }
                """);
        sources.put(new TypeName("fx.Docket"), """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                @StateGraphs public interface Docket extends Machines { Cases cases(); Interfaces interfaces(); }
                """);
    }

    /**
     * In the unnamed package the first segment of a qualified name is a type of that package, never a package, so
     * an input type and a nested host of the unnamed package are written as such and compile.
     */
    @Test
    void anInputTypeAndANestedHostOfTheUnnamedPackageCompile() {
        Map<TypeName, String> sources = unnamedOrders("    interface Payments { }\n", HOSTS_PAYMENTS_REFS,
                PayParameters.ORDER_AND_PAYMENT);
        sources.put(new TypeName("Payment"), "public record Payment(long cents) { }\n");
        sources.put(HOSTS, UNNAMED_HOSTS);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(UnnamedTypes.ORDERS_RUNTIME).contains("graph(Hosts.Payments payments)"),
                result.generated(UnnamedTypes.ORDERS_RUNTIME));
    }

    /**
     * A type of the unnamed package has no name but its own there, which a single-type import of another type of
     * that simple name would hide, so the companion writes that other type qualified instead of importing it.
     */
    @Test
    void aTypeOfTheUnnamedPackageNamedLikeATypeTheCompanionImportsCompiles() {
        Map<TypeName, String> sources = unnamedOrders("", new SimpleName("ObjectsRefs"), PayParameters.ORDER);
        sources.put(new TypeName("Objects"), """
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public final class Objects {
                    @GraphAction public ActionOutcome charge(TransitionContext<Order, OrderStatus, OrderTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        String companion = result.generated(UnnamedTypes.ORDERS_RUNTIME);
        assertTrue(companion.contains("graph(Objects objects)"), companion);
        assertTrue(companion.contains("java.util.Objects.requireNonNull("), companion);
        assertFalse(companion.contains("import java.util.Objects;"), companion);
    }

    /**
     * A member type of the facade named like a top-level type of the unnamed package hides that type throughout
     * the companion, and no other name reaches it there, so the facade is refused with SG603 naming both.
     */
    @Test
    void sg603AMemberTypeOfTheFacadeHidesATypeOfTheUnnamedPackageTheCompanionWrites() {
        Map<TypeName, String> sources = unnamedOrders("    interface Hosts { }\n", HOSTS_PAYMENTS_REFS,
                PayParameters.ORDER);
        sources.put(HOSTS, UNNAMED_HOSTS);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG603), result.describe());
        assertTrue(result.errors().get(0).contains("the companion OrdersRuntime of Orders writes Hosts.Payments, but in"
                + " its scope Hosts names the member type Orders.Hosts, not the type Hosts of the unnamed package:"
                + " rename that member type or the type Hosts"), result.describe());
        assertFalse(result.hasGenerated(UnnamedTypes.ORDERS_RUNTIME), result.describe());
    }

    /**
     * A constant of the facade named like a top-level type of the unnamed package takes that name in the expressions of
     * the companion, such as the call of a static action, and nowhere else: the facade is refused with SG603 naming
     * both only when an expression writes the type.
     */
    @Test
    void sg603AConstantOfTheFacadeHidesATypeOfTheUnnamedPackageAnExpressionOfTheCompanionWrites() {
        Map<TypeName, String> sources = unnamedOrders("    String Hosts = \"x\";\n", HOSTS_PAYMENTS_REFS,
                PayParameters.ORDER);
        sources.put(HOSTS, UNNAMED_HOSTS);

        Compilation.Result instance = Compilation.compileTyped(sources);
        sources.put(HOSTS, UNNAMED_HOSTS.replace("public ActionOutcome", "public static ActionOutcome"));
        Compilation.Result called = Compilation.compileTyped(sources);

        assertTrue(instance.success(), instance.describe());
        assertEquals(List.of("ERROR Orders.java:8:8 [" + DiagnosticCode.SG603 + "] the companion OrdersRuntime of"
                + " Orders writes Hosts.Payments, but in its expressions Hosts names the constant Orders.Hosts, not the"
                + " type Hosts of the unnamed package: rename that constant or the type Hosts"), called.located());
        assertFalse(called.hasGenerated(UnnamedTypes.ORDERS_RUNTIME), called.describe());
    }

    /** The set {@link Fixtures#DOCS_LIBRARY}, whose interface is named {@code name}. */
    private static String libraryNamed(SimpleName name) {
        return Fixtures.DOCS_LIBRARY.replace("interface Library ", "interface " + name + " ");
    }

    /** The entity of the unnamed package, an order, with its states and its transitions. */
    private static Map<TypeName, String> unnamedDomain() {
        Map<TypeName, String> sources = new java.util.LinkedHashMap<>();
        sources.put(UnnamedTypes.ORDER_STATUS, "public enum OrderStatus { NEW, PAID }\n");
        sources.put(UnnamedTypes.ORDER_TRANSITION, "public enum OrderTransition { PAY }\n");
        sources.put(UnnamedTypes.ORDER, """
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Order {
                    @GraphProperty private OrderStatus status = OrderStatus.NEW;
                    @GraphProperty public String id() { return "o1"; }
                    public OrderStatus status() { return status; }
                    public void status(OrderStatus value) { status = value; }
                }
                """);
        return sources;
    }

    /**
     * Orders in the unnamed package, whose facade declares {@code members} and pays an order with the action
     * {@code Charge} of the markers {@code refs} through the operation {@code pay}, which takes {@code parameters};
     * the action's host is left to the caller.
     */
    private static Map<TypeName, String> unnamedOrders(String members, SimpleName refs, PayParameters parameters) {
        Map<TypeName, String> sources = unnamedDomain();
        sources.put(UnnamedTypes.ORDERS, """
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                @GenerateGraphApi
                @OrdersGraph.Definition(initial = OrderStatus.NEW, terminals = OrderStatus.PAID,
                    state = OrderRefs.Status.class, id = OrderRefs.Id.class)
                @OrdersGraph.StatePolicy(state = OrderStatus.NEW, otherwise = "a new order is paid")
                public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                %s    @OrdersGraph.Transition(id = OrderTransition.PAY, from = OrderStatus.NEW, to = OrderStatus.PAID,
                        action = %s.Charge.class)
                    Outcome<Order, OrderStatus, OrderTransition> pay(%s);
                }
                """.formatted(members, refs, parameters.declared));
        return sources;
    }

    /**
     * Whether the volume of the temporary directory, where every compilation of these tests lays out its project,
     * finds a file under a name that differs from the one it was written with in case.
     */
    private static boolean caseInsensitiveTemporaryVolume() throws IOException {
        Path directory = Files.createTempDirectory("graphmaquina-case-");
        try {
            Files.writeString(directory.resolve("case-probe"), "", StandardCharsets.UTF_8);
            return Files.exists(directory.resolve("CASE-PROBE"));
        } finally {
            Files.deleteIfExists(directory.resolve("case-probe"));
            Files.delete(directory);
        }
    }

    @Test
    void setWithEmptyNormalizedNameReportsDiagnosticRatherThanCrashingProcessor() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(new TypeName("fx.__"), libraryNamed(new SimpleName("__")));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG603), result.describe());
    }
}
