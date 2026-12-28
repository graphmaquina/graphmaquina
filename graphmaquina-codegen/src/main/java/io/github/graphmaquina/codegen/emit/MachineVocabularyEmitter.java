package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.annotation.Timeout;
import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MachineParameter;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.AutomaticOrder;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Check;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Choice;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Definition;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.GeneratedVocabulary;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Recovery;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Reject;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.StatePolicy;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Transition;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.symbol.ActionSymbol;
import io.github.graphmaquina.symbol.GuardSymbol;
import io.github.graphmaquina.symbol.HookSymbol;
import io.github.graphmaquina.symbol.PropertySymbol;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Emits the typed vocabulary of one machine: the top-level {@code <Machine>Graph} holding {@code Definition},
 * {@code StatePolicy}, {@code Transition} and {@code Reject} with their repeatable containers,
 * {@code Recovery}, which is written only inside a {@code Transition}, {@code Check} and {@code Choice}, each
 * written on a method, and {@code AutomaticOrder} with its container, which orders the automatic edges of one state.
 *
 * <p>Every element that names a state is declared with the machine's own state enum, every element that names an
 * edge with its own transition enum and every element that gives a reason with the enum of its rejection reasons, so
 * a constant of another enum, such as a state written where an identifier belongs, is a javac error before any
 * processor runs.</p>
 *
 * <p>Every annotation and every element it declares carries a documentation comment. An element's says what the
 * element holds: in an inline {@code {@return}} tag, or, for {@code Definition.afterCommit} and
 * {@code Transition.recoveries}, in a {@code @return} block tag after a description of the element. A {@code javadoc}
 * run over the generated sources, under its default doclint or {@code -Xdoclint:all}, therefore has nothing to warn
 * about in a file the author cannot edit.</p>
 *
 * <p>Nothing is imported: the enums, the machine, the StateGraph types and even {@code java.lang} types are written
 * with their qualified names, so a type of the machine's own package named {@code Class} or {@code String} cannot
 * shadow a name this file uses, and no name this file claims can collide with an import. The vocabulary suppresses
 * the deprecation and removal warnings of the machine and the enums it names, which the author may deprecate and
 * cannot suppress here, as {@link JavaSource#suppressDeprecation} explains.</p>
 *
 * <p>Each name is still read through its first segment, and any type in scope inside this file under that simple
 * name takes the name over. An annotation nested here shadows a type of that name (JLS 6.4.1) and obscures a package
 * of that name. A type of the machine's package, a top-level type generated in that package, this file included, or
 * a public type of {@code java.lang}, which every compilation unit imports on demand, obscures the package the name
 * starts with (JLS 6.4.2). The bootstrap refuses a declaration whose name a type of the package or of
 * {@code java.lang} would take, and {@link #emit} one whose name a nested annotation or a generated type would take,
 * all with {@code SG603} and before anything is written.</p>
 */
final class MachineVocabularyEmitter {

    private static final List<VocabularyAnnotation> ANNOTATIONS = List.of(VocabularyAnnotation.DEFINITION,
        VocabularyAnnotation.STATE_POLICY, VocabularyAnnotation.STATE_POLICIES, VocabularyAnnotation.TRANSITION,
        VocabularyAnnotation.TRANSITIONS, VocabularyAnnotation.RECOVERY, VocabularyAnnotation.REJECT,
        VocabularyAnnotation.REJECTS, VocabularyAnnotation.CHECK, VocabularyAnnotation.CHOICE,
        VocabularyAnnotation.AUTOMATIC_ORDER, VocabularyAnnotation.AUTOMATIC_ORDERS);

    private MachineVocabularyEmitter() {
    }

    /** The canonical name of the vocabulary class generated for {@code graph}, in the facade's own package. */
    static TypeName vocabularyName(GraphDescriptor graph) {
        return graph.packageName().type(new SimpleName(hostName(graph) + "Graph"));
    }

    /** The normalized host name, with invalid spellings anchored to their machine declaration. */
    static SimpleName hostName(GraphDescriptor graph) {
        try {
            return SymbolNames.hostName(graph.facade().within(graph.packageName()));
        } catch (IllegalArgumentException invalid) {
            throw new CodegenException(DiagnosticCode.SG603, Subject.Type.MACHINE.describe(graph.facade())
                + ": " + invalid.getMessage(), graph.origin());
        }
    }

    /** The canonical names of every annotation the vocabulary of {@code graph} declares, in declaration order. */
    static List<TypeName> annotationTypes(GraphDescriptor graph) {
        TypeName vocabulary = vocabularyName(graph);
        return ANNOTATIONS.stream().map(VocabularyAnnotation::simpleName).map(vocabulary::member).toList();
    }

    /**
     * The compilation unit carrying the vocabulary of {@code graph}.
     *
     * @param reasons the enum of the rejection reasons of the machine
     * @param generated the simple names of the top-level types generated in each package
     * @throws CodegenException {@code SG603} if a nested annotation of the vocabulary, or a top-level type generated
     *     in its package, takes over the first segment of the machine or of one of its enums
     */
    static GeneratedSource emit(GraphDescriptor graph, TypeName reasons,
            Map<PackageName, Set<SimpleName>> generated) {
        TypeName vocabulary = vocabularyName(graph);
        SimpleName simpleName = vocabulary.simpleName();
        TypeName machine = graph.facade();
        requireMachineTypesNameable(graph, reasons, simpleName, generated);

        JavaSource source = new JavaSource();
        source.header(graph.packageName(), List.of());
        source.openHolder(simpleName, "Typed graph vocabulary generated for " + JavaSyntax.renderLink(machine) + ".");
        nested(new VocabularyWriter(source, simpleName,
            VocabularyWriter.argumentSource(GeneratedVocabulary.MACHINE, machine)), machine,
            RenderedType.of(graph.stateType()), RenderedType.of(graph.transitionType()), RenderedType.of(reasons));
        source.closeType();
        return new GeneratedSource(vocabulary, source.toString());
    }

    /**
     * Writes the annotations nested in the vocabulary of {@code machine}, whose state and transition types are
     * {@code state} and {@code transition} and whose reasons are of the type {@code reason}, in the order
     * {@link #ANNOTATIONS} names them.
     */
    private static void nested(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition, RenderedType reason) {
        String link = JavaSyntax.renderLink(machine);
        definition(writer, machine, state);
        statePolicy(writer, machine, state, reason);
        writer.container(VocabularyAnnotation.STATE_POLICY, link);
        transition(writer, machine, state, transition);
        writer.container(VocabularyAnnotation.TRANSITION, link);
        recovery(writer, machine, transition);
        reject(writer, machine, state, transition, reason);
        writer.container(VocabularyAnnotation.REJECT, link);
        check(writer, machine, transition);
        choice(writer, machine, transition);
        automaticOrder(writer, machine, state, transition);
        writer.container(VocabularyAnnotation.AUTOMATIC_ORDER, link);
    }

    /**
     * Applies {@link ApiEmitter#requireNameable} to the four types the vocabulary {@code simpleName} of
     * {@code graph} names: the machine, its state enum, its transition enum and the enum of its rejection reasons. It
     * refuses one whose first segment a nested annotation of the vocabulary, or a top-level type generated in its
     * package, takes over.
     *
     * @param reasons the enum of the rejection reasons of the machine
     * @param generated the simple names of the top-level types generated in each package
     */
    private static void requireMachineTypesNameable(GraphDescriptor graph, TypeName reasons, SimpleName simpleName,
            Map<PackageName, Set<SimpleName>> generated) {
        TypeName machine = graph.facade();
        TypeName state = graph.stateType();
        TypeName transition = graph.transitionType();
        Subject.Type unit = Subject.Type.VOCABULARY;
        Map<SimpleName, String> meaningDescriptions = ApiEmitter.meaningDescriptions(simpleName, graph.packageName(),
            ANNOTATIONS.stream().map(VocabularyAnnotation::simpleName).toList(), generated);
        ApiEmitter.requireNameable(unit, simpleName, meaningDescriptions,
            Subject.Type.MACHINE.describe(machine), machine, graph.origin());
        ApiEmitter.requireNameable(unit, simpleName, meaningDescriptions,
            new Subject.PassedType(MachineParameter.STATE).describe(RenderedType.of(state), machine), state,
            graph.origin());
        ApiEmitter.requireNameable(unit, simpleName, meaningDescriptions,
            new Subject.PassedType(MachineParameter.TRANSITION).describe(RenderedType.of(transition), machine),
            transition, graph.origin());
        ApiEmitter.requireNameable(unit, simpleName, meaningDescriptions,
            Subject.Type.REASON_ENUM.describeDeclared(SpelledName.of(reasons), machine), reasons, graph.origin());
    }

    private static void definition(VocabularyWriter writer, TypeName machine, RenderedType state) {
        writer.open(VocabularyAnnotation.DEFINITION,
            "Declares the graph of " + JavaSyntax.renderLink(machine) + ": its initial state, its terminal states,",
            "the states a cycle may return to, when the machine takes its automatic edges, the properties",
            "reading the entity's identity and state, and the default hook edges inherit unless they declare their",
            "own.");
        writer.element(state, Definition.INITIAL, "the initial state, from which every state must be reachable");
        writer.several(state, Definition.TERMINALS, "the terminal states, which no edge leaves");
        writer.several(state, Definition.ALLOWS_CYCLE,
            "the states that allow a cycle, one of which every cycle must pass through");
        writer.element(RenderedType.of(SharedTypeNames.AUTOMATIC_CHAIN), Definition.AUTOMATIC_CHAIN,
            AutomaticChain.AFTER_COMMIT, "when the machine takes its automatic edges; after a commit by default");
        writer.element(classOf(PropertySymbol.class), Definition.STATE,
            "the property that reads and writes the state of the entity");
        writer.element(classOf(PropertySymbol.class), Definition.ID,
            "the property that reads the identity of the entity");
        writer.array(classOf(HookSymbol.class), Definition.AFTER_COMMIT,
            List.of("Default hook for ACTION/MOVE edges; an edge hook replaces it. Empty inherits on an edge."),
            VocabularyWriter.describeAtMostOne("the default hook"));
        writer.close();
    }

    private static void statePolicy(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType reason) {
        writer.open(VocabularyAnnotation.STATE_POLICY,
            "Gives the states it names of " + JavaSyntax.renderLink(machine) + " the reason every identifier each of",
            "them declares no edge for is refused with. A state named twice, in one policy or in two, is refused.");
        writer.element(state.array(), StatePolicy.STATE,
            "the states whose refusals the policy words; with none, it words nothing");
        writer.element(reason, StatePolicy.OTHERWISE,
            "the reason an identifier with no edge from one of those states is refused with");
        writer.close();
    }

    /** The elements of {@code Transition} that mark an edge as a gate or as external. */
    private static void edgeKinds(VocabularyWriter writer) {
        writer.flag(Transition.GATE, "whether the edge is a gate, a self-loop that declares guards at most, needs no "
            + code(Definition.ALLOWS_CYCLE) + " and takes no operation, only checks");
        writer.flag(Transition.EXTERNAL, "whether the edge is external, one that leads to another state and declares"
            + " nothing else, takes no operation and no check");
    }

    /** Writes the elements of an edge that say where a failure of its action leads. */
    private static void failureRoutes(VocabularyWriter writer, RenderedType transition) {
        writer.atMostOne(transition, Transition.ON_FAILURE,
            "the fallback transition of a failure no recovery rule takes");
        writer.several(classOf(Throwable.class), Transition.FAILS_ON,
            "the throwable types of the action admitted as failures, for " + code(Transition.ON_FAILURE));
        writer.array(new RenderedType(writer.reference(VocabularyAnnotation.RECOVERY).value()), Transition.RECOVERIES,
            List.of("The recovery rules of this edge, each a "
                + JavaSyntax.renderLink(writer.reference(VocabularyAnnotation.RECOVERY)) + ", which need an action.",
            "A failed outcome or a throwable of the action takes the transition of the rule that selects",
            "it, the most specific declared type winning across the rules and " + code(Transition.FAILS_ON) + ", and",
            code(Transition.ON_FAILURE) + " stays the fallback. Each transition is resolved from the edge's origin and",
            "entered without its guards or any recovery of its own."), "the recovery rules, none by default");
    }

    private static void transition(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition) {
        writer.open(VocabularyAnnotation.TRANSITION,
            "Declares one edge of " + JavaSyntax.renderLink(machine) + ", identified by " + code(Transition.ID)
                + " from each of",
            "its origins. An absent " + code(Transition.ACTION)
                + " makes the edge a move; a single action makes it an action.",
            "",
            "<p>An " + code(Transition.AUTOMATIC)
                + " edge is one the engine attempts by itself from its origin, in the order of the",
            JavaSyntax.renderLink(writer.reference(VocabularyAnnotation.AUTOMATIC_ORDER))
                + " of that state when it has several. An automatic attempt carries",
            "no input, so the identifier of an automatic edge may not run an operation that takes one.</p>",
            "",
            "<p>A " + code(Transition.GATE)
                + " is a self-loop that only a check asks: its guards and the state's policy answer a",
            JavaSyntax.renderCode(VocabularyAnnotation.CHECK.simpleName())
                + " or a choice that only checks, while a request of its identifier is answered as if the state",
            "had no edge for it. An " + code(Transition.EXTERNAL)
                + " edge is one another system takes: it counts for the structure,",
            "while this machine never takes it.</p>");
        writer.element(transition, Transition.ID, "the identifier of the edge");
        writer.element(state.array(), Transition.FROM, "the states the edge leaves, at least one");
        writer.element(state, Transition.TO, "the state the edge enters");
        writer.array(classOf(ActionSymbol.class), Transition.ACTION,
            "the action of the edge, at most one; none makes the edge a move");
        writer.several(classOf(GuardSymbol.class), Transition.GUARDS,
            "the guards of the edge, run in declaration order");
        failureRoutes(writer, transition);
        writer.atMostOne(RenderedType.of(Timeout.class), Transition.TIMEOUT, "the timeout of the asynchronous action");
        writer.flag(Transition.AUTOMATIC, "whether the edge is automatic, tried from its origin after a commit, or only"
            + " on advance when the " + VocabularyAnnotation.DEFINITION.simpleName() + "'s "
            + Definition.AUTOMATIC_CHAIN.memberName() + " is " + AutomaticChain.ON_ADVANCE.name());
        writer.flag(Transition.ON_FAILURE_CONTINUES, "whether the " + code(Transition.ON_FAILURE)
            + " route continues the chain of automatic attempts");
        edgeKinds(writer);
        writer.array(classOf(HookSymbol.class), Transition.AFTER_COMMIT,
            "the hook run after the edge commits, at most one; none inherits the default hook of the "
                + JavaSyntax.renderCode(VocabularyAnnotation.DEFINITION.simpleName())
                + ", except on a gate or an external edge, which this machine never commits");
        writer.close();
    }

    private static void recovery(VocabularyWriter writer, TypeName machine, RenderedType transition) {
        String ownFailures = "own " + code(Transition.FAILS_ON);
        writer.open(VocabularyAnnotation.RECOVERY,
            "One recovery rule in the "
                + writer.describeElement(Transition.RECOVERIES, VocabularyAnnotation.TRANSITION) + " of",
            JavaSyntax.renderLink(machine) + ". A failed outcome the edge's action returns with " + code(Recovery.KIND)
                + ", or a",
            "throwable the action fails with whose most specific declared type is one of " + code(Recovery.FAILS_ON)
                + ",",
            "none by default, takes " + code(Recovery.TRANSITION) + ", and the call's failed outcome reports",
            code(Recovery.KIND) + " as its failure kind.",
            "",
            "<p>The most specific declared type wins across the whole edge, whether a rule or the edge's",
            ownFailures + " declares it, and declaration order never matters. A type of the edge's",
            ownFailures + ", and a failed outcome that carries no kind or one no rule declares, take",
            "the edge's " + code(Transition.ON_FAILURE) + ", the fallback, when it declares one. "
                + code(Recovery.TRANSITION) + " is",
            "resolved from the origin the entity is in, so an edge with that identifier must leave every",
            "origin of the declaring edge. Entered as a recovery, that edge runs without its guards and",
            "applies no rule or fallback of its own: a recovery never chains.</p>",
            "",
            "<p>With " + code(Recovery.CONTINUE_CHAIN)
                + " the rule also continues the chain of automatic attempts: the chain goes on",
            "from the state the transition enters, which must have an automatic edge.</p>");
        writer.element(classOf(FailureKind.class), Recovery.KIND,
            "the failure kind the rule takes");
        writer.element(transition, Recovery.TRANSITION,
            "the transition the rule takes, resolved from the origin the entity is in");
        writer.several(classOf(Throwable.class), Recovery.FAILS_ON,
            "the throwable types of the action the rule takes");
        writer.flag(Recovery.CONTINUE_CHAIN,
            "whether the rule continues the chain of automatic attempts after it takes its transition");
        writer.close();
    }

    private static void reject(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition, RenderedType reason) {
        writer.open(VocabularyAnnotation.REJECT,
            "Refuses one identifier of " + JavaSyntax.renderLink(machine) + " from one state, with an explicit",
            "reason that overrides that state's policy.");
        writer.element(state, Reject.FROM, "the state the identifier is refused from");
        writer.element(transition, Reject.TRANSITION, "the identifier refused");
        writer.element(reason, Reject.REASON, "the reason the identifier is refused with");
        writer.close();
    }

    private static void check(VocabularyWriter writer, TypeName machine, RenderedType transition) {
        writer.open(VocabularyAnnotation.CHECK,
            methodOf(machine) + " checks, without running it, whether the",
            "operation that owns " + code(Check.ID) + " may pass its admission conditions now.");
        writer.element(transition, Check.ID, "the identifier of the operation the method checks");
        writer.close();
    }

    private static void choice(VocabularyWriter writer, TypeName machine, RenderedType transition) {
        writer.open(VocabularyAnnotation.CHOICE,
            methodOf(machine) + " runs, or checks without running it,",
            "the first of its candidate identifiers that is admitted for the entity in the state it is in now.");
        writer.element(transition.array(), Choice.VALUE, "the candidate identifiers, in the order a call tries them");
        writer.close();
    }

    private static void automaticOrder(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition) {
        writer.open(VocabularyAnnotation.AUTOMATIC_ORDER,
            "Orders the automatic edges that leave one state of " + JavaSyntax.renderLink(machine)
                + ": the chain tries",
            "them in the order " + code(AutomaticOrder.TRANSITIONS) + " names them, each exactly once.");
        writer.element(state, AutomaticOrder.FROM, "the state whose automatic edges the order sorts");
        writer.element(transition.array(), AutomaticOrder.TRANSITIONS,
            "the identifiers of those edges, in the order the chain tries them");
        writer.close();
    }

    /** Opens the comment of an annotation that declares a method of {@code machine}: what the method does follows. */
    private static String methodOf(TypeName machine) {
        return "Declares a method of " + JavaSyntax.renderLink(machine) + " that";
    }

    /** {@code element} as the documentation comments of the vocabulary write it. */
    private static String code(AnnotationElement element) {
        return JavaSyntax.renderCode(element.memberName());
    }

    /** The type of an element that names a class of {@code bound} or below it, such as a generated symbol. */
    static RenderedType classOf(Class<?> bound) {
        return RenderedType.of(Class.class).withArguments(List.of(RenderedType.of(bound).asUpperBound()));
    }
}
