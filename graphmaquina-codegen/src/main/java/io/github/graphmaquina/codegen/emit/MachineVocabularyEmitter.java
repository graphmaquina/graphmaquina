package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.annotation.Timeout;
import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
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
 * <p>Every element that names a state is declared with the machine's own state enum and every element that
 * names an edge is declared with its own transition enum, so a constant of another machine, or a state written
 * where an identifier belongs, is a javac error before any processor runs.</p>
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
 * cannot suppress here, as {@link JavaSource#SUPPRESS_DEPRECATION_LINE} explains.</p>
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
            throw new CodegenException(DiagnosticCode.SG603, "the machine " + graph.facade() + ": "
                + invalid.getMessage(), graph.origin());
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
     * @param generated the simple names of the top-level types generated in each package
     * @throws CodegenException {@code SG603} if a nested annotation of the vocabulary, or a top-level type generated
     *     in its package, takes over the first segment of the machine or of one of its enums
     */
    static GeneratedSource emit(GraphDescriptor graph, Map<PackageName, Set<SimpleName>> generated) {
        TypeName vocabulary = vocabularyName(graph);
        SimpleName simpleName = vocabulary.simpleName();
        TypeName machine = graph.facade();
        requireMachineTypesNameable(graph, simpleName, generated);

        JavaSource source = new JavaSource();
        source.header(graph.packageName(), List.of());
        source.javadoc("Typed graph vocabulary generated for {@link " + machine + "}.",
            "",
            "<p>" + JavaSource.NOTICE_TEXT + "</p>");
        source.line(JavaSource.SUPPRESS_DEPRECATION_LINE);
        source.openHolder(simpleName);
        nested(new VocabularyWriter(source, simpleName,
            VocabularyWriter.argumentSource(GeneratedVocabulary.MACHINE, machine)), machine,
            RenderedType.of(graph.stateType()), RenderedType.of(graph.transitionType()));
        source.closeType();
        return new GeneratedSource(vocabulary, source.toString());
    }

    /**
     * Writes the annotations nested in the vocabulary of {@code machine}, whose state and transition types are
     * {@code state} and {@code transition}, in the order {@link #ANNOTATIONS} names them.
     */
    private static void nested(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition) {
        String link = "{@link " + machine + "}";
        definition(writer, machine, state);
        statePolicy(writer, machine, state);
        writer.container(VocabularyAnnotation.STATE_POLICY, link);
        transition(writer, machine, state, transition);
        writer.container(VocabularyAnnotation.TRANSITION, link);
        recovery(writer, machine, transition);
        reject(writer, machine, state, transition);
        writer.container(VocabularyAnnotation.REJECT, link);
        check(writer, machine, transition);
        choice(writer, machine, transition);
        automaticOrder(writer, machine, state, transition);
        writer.container(VocabularyAnnotation.AUTOMATIC_ORDER, link);
    }

    /**
     * Applies {@link ApiEmitter#requireNameable} to the three types the vocabulary {@code simpleName} of
     * {@code graph} names: the machine, its state enum and its transition enum. It refuses one whose first segment a
     * nested annotation of the vocabulary, or a top-level type generated in its package, takes over.
     *
     * @param generated the simple names of the top-level types generated in each package
     */
    private static void requireMachineTypesNameable(GraphDescriptor graph, SimpleName simpleName,
            Map<PackageName, Set<SimpleName>> generated) {
        TypeName machine = graph.facade();
        TypeName state = graph.stateType();
        TypeName transition = graph.transitionType();
        String unit = "the vocabulary " + simpleName;
        Map<SimpleName, String> meaningDescriptions = ApiEmitter.meaningDescriptions(simpleName, graph.packageName(),
            ANNOTATIONS.stream().map(VocabularyAnnotation::simpleName).toList(), generated);
        ApiEmitter.requireNameable(unit, meaningDescriptions, "the machine " + machine, machine, graph.origin());
        ApiEmitter.requireNameable(unit, meaningDescriptions, "the state type " + state + " of " + machine, state,
            graph.origin());
        ApiEmitter.requireNameable(unit, meaningDescriptions, "the transition type " + transition + " of " + machine,
            transition, graph.origin());
    }

    private static void definition(VocabularyWriter writer, TypeName machine, RenderedType state) {
        writer.open(VocabularyAnnotation.DEFINITION,
            "Declares the graph of {@link " + machine + "}: its initial state, its terminal states,",
            "the states a cycle may return to, when the machine takes its automatic edges, the properties",
            "reading the entity's identity and state, and the default hook edges inherit unless they declare their",
            "own.");
        writer.element(state, Definition.INITIAL, "the initial state, from which every state must be reachable");
        writer.element(state.array(), Definition.TERMINALS, "{}",
            "the terminal states, which no edge leaves" + VocabularyWriter.NO_DEFAULT_SUFFIX);
        writer.element(state.array(), Definition.ALLOWS_CYCLE, "{}",
            "the states that allow a cycle, one of which every cycle must pass through"
                + VocabularyWriter.NO_DEFAULT_SUFFIX);
        writer.element(RenderedType.of(SharedTypeNames.AUTOMATIC_CHAIN), Definition.AUTOMATIC_CHAIN,
            SharedTypeNames.AUTOMATIC_CHAIN + "." + AutomaticChain.AFTER_COMMIT.name(),
            "when the machine takes its automatic edges; after a commit by default");
        writer.element(classOf(PropertySymbol.class), Definition.STATE,
            "the property that reads and writes the state of the entity");
        writer.element(classOf(PropertySymbol.class), Definition.ID,
            "the property that reads the identity of the entity");
        writer.array(classOf(HookSymbol.class), Definition.AFTER_COMMIT,
            "Default hook for ACTION/MOVE edges; an edge hook replaces it. Empty inherits on an edge.",
            "",
            "@return the default hook" + VocabularyWriter.AT_MOST_ONE_SUFFIX);
        writer.close();
    }

    private static void statePolicy(VocabularyWriter writer, TypeName machine, RenderedType state) {
        writer.open(VocabularyAnnotation.STATE_POLICY,
            "Gives the states it names of {@link " + machine + "} the reason every identifier each of",
            "them declares no edge for is refused with. A state named twice, in one policy or in two, is refused.");
        writer.element(state.array(), StatePolicy.STATE,
            "the states whose refusals the policy words; with none, it words nothing");
        writer.element(RenderedType.of(String.class), StatePolicy.OTHERWISE,
            "the reason an identifier with no edge from one of those states is refused with");
        writer.close();
    }

    /** The elements of {@code Transition} that mark an edge as a gate or as external. */
    private static void edgeKinds(VocabularyWriter writer) {
        writer.element(RenderedType.of(boolean.class), Transition.GATE, "false",
            "whether the edge is a gate, a self-loop that declares guards at most, needs no {@code allowsCycle} and"
                + " takes no operation, only checks; false by default");
        writer.element(RenderedType.of(boolean.class), Transition.EXTERNAL, "false",
            "whether the edge is external, one that leads to another state and declares nothing else, takes no"
                + " operation and no check; false by default");
    }

    private static void transition(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition) {
        writer.open(VocabularyAnnotation.TRANSITION,
            "Declares one edge of {@link " + machine + "}, identified by {@code id} from each of",
            "its origins. An absent {@code action} makes the edge a move; a single action makes it an action.",
            "",
            "<p>An {@code automatic} edge is one the engine attempts by itself from its origin, in the order of the",
            "{@link " + writer.reference(VocabularyAnnotation.AUTOMATIC_ORDER) + "} of that state when it has several."
                + " An automatic attempt carries",
            "no input, so the identifier of an automatic edge may not run an operation that takes one.</p>",
            "",
            "<p>A {@code gate} is a self-loop that only a check asks: its guards and the state's policy answer a",
            "{@code Check} or a choice that only checks, while a request of its identifier is answered as if the state",
            "had no edge for it. An {@code external} edge is one another system takes: it counts for the structure,",
            "while this machine never takes it.</p>");
        writer.element(transition, Transition.ID, "the identifier of the edge");
        writer.element(state.array(), Transition.FROM, "the states the edge leaves, at least one");
        writer.element(state, Transition.TO, "the state the edge enters");
        writer.element(classOf(ActionSymbol.class).array(), Transition.ACTION, "{}",
            "the action of the edge, at most one; none makes the edge a move");
        writer.element(classOf(GuardSymbol.class).array(), Transition.GUARDS, "{}",
            "the guards of the edge, run in declaration order" + VocabularyWriter.NO_DEFAULT_SUFFIX);
        writer.element(transition.array(), Transition.ON_FAILURE, "{}",
            "the fallback transition of a failure no recovery rule takes" + VocabularyWriter.AT_MOST_ONE_SUFFIX);
        writer.element(classOf(Throwable.class).array(), Transition.FAILS_ON, "{}",
            "the throwable types of the action admitted as failures, for {@code onFailure}"
                + VocabularyWriter.NO_DEFAULT_SUFFIX);
        writer.array(new RenderedType(writer.reference(VocabularyAnnotation.RECOVERY).value()), Transition.RECOVERIES,
            "The recovery rules of this edge, each a {@link " + writer.reference(VocabularyAnnotation.RECOVERY)
                + "}, which need an action.",
            "A failed outcome or a throwable of the action takes the transition of the rule that selects",
            "it, the most specific declared type winning across the rules and {@code failsOn}, and",
            "{@code onFailure} stays the fallback. Each transition is resolved from the edge's origin and",
            "entered without its guards or any recovery of its own.",
            "",
            "@return the recovery rules, none by default");
        writer.element(RenderedType.of(Timeout.class).array(), Transition.TIMEOUT, "{}",
            "the timeout of the asynchronous action" + VocabularyWriter.AT_MOST_ONE_SUFFIX);
        writer.element(RenderedType.of(boolean.class), Transition.AUTOMATIC, "false",
            "whether the edge is automatic, tried from its origin after a commit, or only on advance when the"
                + " Definition's automaticChain is ON_ADVANCE; false by default");
        writer.element(RenderedType.of(boolean.class), Transition.ON_FAILURE_CONTINUES, "false",
            "whether the {@code onFailure} route continues the chain of automatic attempts; false by default");
        edgeKinds(writer);
        writer.element(classOf(HookSymbol.class).array(), Transition.AFTER_COMMIT, "{}",
            "the hook run after the edge commits, at most one; none inherits the default hook of the"
                + " {@code Definition}, except on a gate or an external edge, which this machine never commits");
        writer.close();
    }

    private static void recovery(VocabularyWriter writer, TypeName machine, RenderedType transition) {
        writer.open(VocabularyAnnotation.RECOVERY,
            "One recovery rule in the {@code recoveries} of a {@link "
                + writer.reference(VocabularyAnnotation.TRANSITION) + "} of",
            "{@link " + machine + "}. A failed outcome the edge's action returns with {@code kind}, or a",
            "throwable the action fails with whose most specific declared type is one of {@code failsOn},",
            "none by default, takes {@code transition}, and the call's failed outcome reports",
            "{@code kind} as its failure kind.",
            "",
            "<p>The most specific declared type wins across the whole edge, whether a rule or the edge's",
            "own {@code failsOn} declares it, and declaration order never matters. A type of the edge's",
            "own {@code failsOn}, and a failed outcome that carries no kind or one no rule declares, take",
            "the edge's {@code onFailure}, the fallback, when it declares one. {@code transition} is",
            "resolved from the origin the entity is in, so an edge with that identifier must leave every",
            "origin of the declaring edge. Entered as a recovery, that edge runs without its guards and",
            "applies no rule or fallback of its own: a recovery never chains.</p>",
            "",
            "<p>With {@code continueChain} the rule also continues the chain of automatic attempts: the chain goes on",
            "from the state the transition enters, which must have an automatic edge.</p>");
        writer.element(classOf(FailureKind.class), Recovery.KIND,
            "the failure kind the rule takes");
        writer.element(transition, Recovery.TRANSITION,
            "the transition the rule takes, resolved from the origin the entity is in");
        writer.element(classOf(Throwable.class).array(), Recovery.FAILS_ON, "{}",
            "the throwable types of the action the rule takes" + VocabularyWriter.NO_DEFAULT_SUFFIX);
        writer.element(RenderedType.of(boolean.class), Recovery.CONTINUE_CHAIN, "false",
            "whether the rule continues the chain of automatic attempts after it takes its transition;"
                + " false by default");
        writer.close();
    }

    private static void reject(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition) {
        writer.open(VocabularyAnnotation.REJECT,
            "Refuses one identifier of {@link " + machine + "} from one state, with an explicit",
            "reason that overrides that state's policy.");
        writer.element(state, Reject.FROM, "the state the identifier is refused from");
        writer.element(transition, Reject.TRANSITION, "the identifier refused");
        writer.element(RenderedType.of(String.class), Reject.REASON, "the reason the identifier is refused with");
        writer.close();
    }

    private static void check(VocabularyWriter writer, TypeName machine, RenderedType transition) {
        writer.open(VocabularyAnnotation.CHECK,
            "Declares a method of {@link " + machine + "} that checks, without running it, whether the",
            "operation that owns {@code id} may pass its admission conditions now.");
        writer.element(transition, Check.ID, "the identifier of the operation the method checks");
        writer.close();
    }

    private static void choice(VocabularyWriter writer, TypeName machine, RenderedType transition) {
        writer.open(VocabularyAnnotation.CHOICE,
            "Declares a method of {@link " + machine + "} that runs, or checks without running it,",
            "the first of its candidate identifiers that is admitted for the entity in the state it is in now.");
        writer.element(transition.array(), Choice.VALUE, "the candidate identifiers, in the order a call tries them");
        writer.close();
    }

    private static void automaticOrder(VocabularyWriter writer, TypeName machine, RenderedType state,
            RenderedType transition) {
        writer.open(VocabularyAnnotation.AUTOMATIC_ORDER,
            "Orders the automatic edges that leave one state of {@link " + machine + "}: the chain tries",
            "them in the order {@code transitions} names them, each exactly once.");
        writer.element(state, AutomaticOrder.FROM, "the state whose automatic edges the order sorts");
        writer.element(transition.array(), AutomaticOrder.TRANSITIONS,
            "the identifiers of those edges, in the order the chain tries them");
        writer.close();
    }

    /** The type of an element that names a class of {@code bound} or below it, such as a generated symbol. */
    static RenderedType classOf(Class<?> bound) {
        return RenderedType.of(Class.class).withArguments(List.of(RenderedType.of(bound).asUpperBound()));
    }
}
