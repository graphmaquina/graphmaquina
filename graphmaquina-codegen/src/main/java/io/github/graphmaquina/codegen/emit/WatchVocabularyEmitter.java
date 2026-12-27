package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MachineParameter;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Exit;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.GeneratedVocabulary;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Submachine;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Watch;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.When;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import io.github.graphmaquina.symbol.ConditionSymbol;
import io.github.graphmaquina.symbol.LookupSymbol;
import io.github.graphmaquina.symbol.PropertySymbol;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Emits the vocabulary of one ordered pair of machines: the top-level {@code <Owner><Peer>} declared in the
 * owner's package, holding {@code Watch}, its repeatable container and {@code When}, then {@code Submachine}, its
 * repeatable container and {@code Exit}.
 *
 * <p>The pair is fixed by the vocabulary itself, so no declaration repeats it. The owner's state enum types the state
 * being watched, the owner's transition enum types the edge each rule executes, and the peer's state enum types the
 * three filters, which makes a constant of the wrong machine a javac error rather than a diagnostic of this tool. In
 * the same way the owner's state enum types the state that holds a sub-machine, the peer's state enum the terminal
 * state of each exit, and the owner's transition enum the transition that exit selects. As in the machine vocabulary,
 * nothing is imported and every name this file does not declare itself is written qualified, so the pair's name can
 * never collide with an import, as {@code RetentionPolicy} would, and the deprecation and removal warnings of the
 * machines and the enums it names are suppressed, as {@link JavaSource#suppressDeprecation} explains. Its
 * annotations carry documentation comments as those of the machine vocabulary do, and each of their elements says what
 * it holds in an inline {@code {@return}} tag.</p>
 *
 * <p>Each name is still read through its first segment, and any type in scope here under that simple name takes the
 * name over: an annotation nested here shadows a type of that name (JLS 6.4.1) and obscures a package of that name,
 * and a type of the owner's package, a top-level type generated in that package, this file included, or a public
 * type of {@code java.lang} obscures the package it starts with (JLS 6.4.2). The bootstrap refuses a declaration
 * whose name a type of the package or of {@code java.lang} would take, and {@link #emit} one whose name a nested
 * annotation or a generated type would take, all with {@code SG603}.</p>
 */
final class WatchVocabularyEmitter {

    private static final List<VocabularyAnnotation> ANNOTATIONS = List.of(VocabularyAnnotation.WATCH,
        VocabularyAnnotation.WATCHES, VocabularyAnnotation.WHEN, VocabularyAnnotation.SUBMACHINE,
        VocabularyAnnotation.SUBMACHINES, VocabularyAnnotation.EXIT);

    private WatchVocabularyEmitter() {
    }

    /** The canonical name of the vocabulary of the pair {@code owner} over {@code peer}, in the owner's package. */
    static TypeName vocabularyName(GraphDescriptor owner, GraphDescriptor peer) {
        return owner.packageName().type(new SimpleName(
            MachineVocabularyEmitter.hostName(owner).value() + MachineVocabularyEmitter.hostName(peer)));
    }

    /** The canonical names of the annotations the pair declares, in declaration order. */
    static List<TypeName> annotationTypes(GraphDescriptor owner, GraphDescriptor peer) {
        TypeName vocabulary = vocabularyName(owner, peer);
        return ANNOTATIONS.stream().map(VocabularyAnnotation::simpleName).map(vocabulary::member).toList();
    }

    /**
     * The compilation unit carrying the vocabulary of the pair {@code owner} over {@code peer}.
     *
     * @param generated the simple names of the top-level types generated in each package
     * @throws io.github.graphmaquina.codegen.CodegenException {@code SG603} if a nested annotation of the
     *     vocabulary, or a top-level type generated in the owner's package, takes over the first segment of a
     *     machine or an enum it names
     */
    static GeneratedSource emit(GraphDescriptor owner, GraphDescriptor peer,
            Map<PackageName, Set<SimpleName>> generated) {
        TypeName vocabulary = vocabularyName(owner, peer);
        SimpleName simpleName = vocabulary.simpleName();
        requirePairTypesNameable(owner, peer, simpleName, generated);

        JavaSource source = new JavaSource();
        source.header(owner.packageName(), List.of());
        String machines = JavaSyntax.renderLink(owner.facade()) + " over " + JavaSyntax.renderLink(peer.facade());
        source.openHolder(simpleName, "Typed vocabulary generated for the pair " + machines
            + ": its watch and sub-machine annotations.");

        VocabularyWriter writer = new VocabularyWriter(source, simpleName,
            VocabularyWriter.argumentSource(GeneratedVocabulary.MACHINE, owner.facade()) + ", "
                + VocabularyWriter.argumentSource(GeneratedVocabulary.PEER, peer.facade()));
        watch(writer, owner);
        writer.container(VocabularyAnnotation.WATCH, machines);
        when(writer, owner, peer);
        submachine(writer, owner, peer);
        writer.container(VocabularyAnnotation.SUBMACHINE, machines);
        exit(writer, owner, peer);

        source.closeType();
        return new GeneratedSource(vocabulary, source.toString());
    }

    /**
     * Applies {@link ApiEmitter#requireNameable} to the types the pair vocabulary {@code simpleName} of {@code owner}
     * over {@code peer} names: both machines, the owner's state and transition enums and the peer's state enum. It
     * refuses one whose first segment a nested annotation of the vocabulary, or a top-level type generated in the
     * owner's package, takes over.
     *
     * @param generated the simple names of the top-level types generated in each package
     */
    private static void requirePairTypesNameable(GraphDescriptor owner, GraphDescriptor peer, SimpleName simpleName,
            Map<PackageName, Set<SimpleName>> generated) {
        Subject.PassedType state = new Subject.PassedType(MachineParameter.STATE);
        Map<TypeName, String> named = new LinkedHashMap<>();
        named.put(owner.facade(), Subject.Type.MACHINE.describe(owner.facade()));
        named.put(peer.facade(), Subject.Type.PEER_MACHINE.describe(peer.facade()));
        named.put(owner.stateType(), state.describe(RenderedType.of(owner.stateType()), owner.facade()));
        named.put(owner.transitionType(), new Subject.PassedType(MachineParameter.TRANSITION)
            .describe(RenderedType.of(owner.transitionType()), owner.facade()));
        named.put(peer.stateType(), state.describe(RenderedType.of(peer.stateType()), peer.facade()));
        Map<SimpleName, String> meaningDescriptions = ApiEmitter.meaningDescriptions(simpleName, owner.packageName(),
            ANNOTATIONS.stream().map(VocabularyAnnotation::simpleName).toList(), generated);
        for (Map.Entry<TypeName, String> name : named.entrySet()) {
            ApiEmitter.requireNameable(Subject.Type.PAIR_VOCABULARY, simpleName, meaningDescriptions, name.getValue(),
                name.getKey(), owner.origin());
        }
    }

    private static void watch(VocabularyWriter writer, GraphDescriptor owner) {
        writer.open(VocabularyAnnotation.WATCH,
            "Watches the peers of " + JavaSyntax.renderLink(owner.facade()) + " while it is in one state and",
            "executes the transition of the first rule that holds.");
        RenderedType property = MachineVocabularyEmitter.classOf(PropertySymbol.class);
        writer.element(RenderedType.of(owner.stateType()), Watch.STATE,
            "the state of the owner in which its peers are watched");
        writer.element(property, Watch.PEERS, "the property of the owner that reads its peers");
        writer.array(property, Watch.OWNER, eitherOwner("the property of a peer that reads its owner, as an "
            + JavaSyntax.renderCode(TypeName.of(Optional.class).simpleName())
            + ", empty for a peer without one, or as the owner itself, never null"));
        writer.array(MachineVocabularyEmitter.classOf(LookupSymbol.class), Watch.OWNER_LOOKUP,
            eitherOwner("the exported lookup that finds the owner of a peer, "
                + JavaSyntax.renderCode("Optional<Owner> name(Peer)") + ", empty for a peer without one"));
        writer.element(writer.array(VocabularyAnnotation.WHEN), Watch.RULES,
            "the rules, in order: the first that holds is applied");
        writer.close();
    }

    /** {@code description}, of one of the two elements that find a peer's owner, with how they exclude each other. */
    private static String eitherOwner(String description) {
        return description + "; at most one, and a watch declares exactly one of " + Watch.OWNER.memberName() + " and "
            + Watch.OWNER_LOOKUP.memberName();
    }

    /** Adds the transition of {@code owner} to what the documentation comment of an annotation says it names. */
    private static String andTransitionOf(GraphDescriptor owner) {
        return "and the transition of " + JavaSyntax.renderLink(owner.facade());
    }

    private static void when(VocabularyWriter writer, GraphDescriptor owner, GraphDescriptor peer) {
        writer.open(VocabularyAnnotation.WHEN,
            "One watch rule: the condition or the filter over the peers' states that must hold,",
            andTransitionOf(owner) + " the entity executes.");
        writer.atMostOne(MachineVocabularyEmitter.classOf(ConditionSymbol.class), When.CONDITION,
            "the condition that must hold");
        writer.several(RenderedType.of(peer.stateType()), When.ALL_IN,
            "the state all the peers, at least one, must be in");
        writer.several(RenderedType.of(peer.stateType()), When.ANY_IN, "the state at least one peer must be in");
        writer.several(RenderedType.of(peer.stateType()), When.NONE_IN,
            "the state no peer may be in, which holds for no peers too");
        writer.element(RenderedType.of(owner.transitionType()), When.TRANSITION,
            "the transition the owner executes when the rule holds");
        writer.close();
    }

    private static void submachine(VocabularyWriter writer, GraphDescriptor owner, GraphDescriptor peer) {
        writer.open(VocabularyAnnotation.SUBMACHINE,
            "One sub-machine of " + JavaSyntax.renderLink(owner.facade()) + ": the state of "
                + JavaSyntax.renderLink(owner.facade()) + " that holds a " + JavaSyntax.renderLink(peer.facade()) + ",",
            "how to reach the child from the parent and back, " + andTransitionOf(owner),
            "each terminal state of the child selects.");
        RenderedType property = MachineVocabularyEmitter.classOf(PropertySymbol.class);
        writer.element(RenderedType.of(owner.stateType()), Submachine.STATE,
            "the state of the parent that holds the child");
        writer.atMostOne(property, Submachine.CHILD, "the property of the parent that reads the child");
        writer.atMostOne(property, Submachine.PARENT, "the property of the child that reads the parent");
        writer.atMostOne(MachineVocabularyEmitter.classOf(LookupSymbol.class), Submachine.PARENT_LOOKUP,
            "the lookup that finds the parent of a child");
        writer.element(writer.array(VocabularyAnnotation.EXIT), Submachine.EXITS,
            "the exits, one per terminal state of the child");
        writer.close();
    }

    private static void exit(VocabularyWriter writer, GraphDescriptor owner, GraphDescriptor peer) {
        writer.open(VocabularyAnnotation.EXIT,
            "One exit in the " + writer.describeElement(Submachine.EXITS, VocabularyAnnotation.SUBMACHINE)
                + ": a terminal state of "
                + JavaSyntax.renderLink(peer.facade()),
            andTransitionOf(owner) + " it selects.");
        writer.element(RenderedType.of(peer.stateType()), Exit.ON, "the terminal state of the child");
        writer.element(RenderedType.of(owner.transitionType()), Exit.TRANSITION,
            "the transition of the parent that state selects");
        writer.close();
    }
}
