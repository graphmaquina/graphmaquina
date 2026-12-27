package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Watch;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.When;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.Property;
import io.github.graphmaquina.processor.model.RuleKind;
import io.github.graphmaquina.processor.model.RuleModel;
import io.github.graphmaquina.processor.model.WatchModel;
import io.github.graphmaquina.processor.model.WatchOwner;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;

/**
 * Reads the watches a machine declares with the vocabulary generated for each of its pairs.
 *
 * <p>The identity of each {@code Watch} is checked by {@link TypedPairs}: it was generated for this very facade,
 * over a peer the facade declares with {@code @GraphPeers}. What the language itself refuses — a constant of the
 * wrong enum in {@code state}, {@code transition} or a filter — is left to javac, which has already reported it at
 * the exact value, and is never wrapped in a diagnostic of this tool.</p>
 *
 * <p>Everything else is resolved through the same resolvers the rest of the typed frontend uses: the peers of
 * the entity are a property, the owner of a peer is a property of the peer or an exported lookup, which
 * {@link WatchOwnerReader} reads, and a condition is a symbol resolved against the machine and its peer together, so
 * the method the generated code calls is the one the author marked.</p>
 *
 * <p>The companion of the watching machine names the peer's entity and enums, so a peer is refused as
 * {@code SG509} when its entity is a parameterized type, or when one of those types is not accessible from the
 * package the companion is generated in.</p>
 */
final class TypedWatchReader {

    /** The four elements of a rule, exactly one of which a {@code When} declares. */
    private static final List<When> ALTERNATIVES = List.of(When.CONDITION, When.ALL_IN, When.ANY_IN, When.NONE_IN);

    private final VocabularyRegistry vocabulary;
    private final TypedPairs pairs;
    private final PropertyResolver properties;
    private final SymbolResolver symbols;
    private final Diagnostics diagnostics;
    private final Annotations annotations;
    private final WatchOwnerReader owners;

    TypedWatchReader(VocabularyRegistry vocabulary, TypedPairs pairs, PropertyResolver properties,
            SymbolResolver symbols, Signatures signatures, Diagnostics diagnostics) {
        this.vocabulary = vocabulary;
        this.pairs = pairs;
        this.properties = properties;
        this.symbols = symbols;
        this.diagnostics = diagnostics;
        this.annotations = new Annotations(signatures.elements());
        this.owners = new WatchOwnerReader(properties, symbols, signatures, diagnostics, annotations);
    }

    /**
     * The watches {@code facade} declares, in the order it spells them; a watch with a problem is left out, and one
     * whose problem this processor reports makes the machine's own builder refuse the machine as a whole. The peer of
     * every watch whose identity holds is added to {@code used}.
     */
    List<WatchModel> read(TypeElement facade, MachineTypes machine, TypedPairs.Peers peers, Set<TypeName> used) {
        Set<StateName> states = new LinkedHashSet<>();
        List<WatchModel> watches = new ArrayList<>();
        for (AnnotationMirror watch : vocabulary.findAll(facade, VocabularyKind.WATCH)) {
            Optional<TypeName> peer = pairs.peer(facade, watch, peers, TypedPairs.PeerUse.WATCH);
            if (peer.isEmpty()) {
                continue;
            }
            used.add(peer.get());
            peers.usablePeer(peer.get()).flatMap((TypeElement peerElement) -> read(facade, watch, machine,
                    peerElement, states)).ifPresent(watches::add);
        }
        return List.copyOf(watches);
    }

    /** One watch of {@code facade} over {@code peerElement}, or empty when it has a problem, which was reported. */
    private Optional<WatchModel> read(TypeElement facade, AnnotationMirror watch, MachineTypes machine,
            TypeElement peerElement, Set<StateName> states) {
        int before = diagnostics.errors();
        Annotations.Values<Watch> values = annotations.values(watch);
        Optional<AnnotationValue> declaredState = values.find(Watch.STATE);
        Optional<AnnotationValue> declaredPeers = values.find(Watch.PEERS);
        Optional<AnnotationValue> declaredRules = values.find(Watch.RULES);
        if (declaredState.isEmpty() || declaredPeers.isEmpty() || declaredRules.isEmpty()) {
            // javac refuses a Watch that omits an element it requires, and leaves that element out.
            return Optional.empty();
        }
        Optional<MachineTypes> resolved = pairs.peerTypes(facade, watch, peerElement, TypedPairs.PeerUse.WATCH);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        MachineTypes peer = resolved.get();
        if (!reachable(facade, watch, peer)) {
            return Optional.empty();
        }
        Optional<StateName> state = TypedValues.state(declaredState.get(), machine);
        if (state.isEmpty()) {
            return Optional.empty();
        }
        if (!states.add(state.get())) {
            DiagnosticAnchor.of(facade, watch, declaredState.get()).report(diagnostics, DiagnosticCode.SG403,
                    DiagnosticMessages.describeSecondWatch(state.get()));
        }
        Optional<Property> peersOf = TypedValues.symbol(declaredPeers.get()).flatMap((TypeMirror property) ->
                properties.peers(property, machine, peer, DiagnosticAnchor.of(facade, watch, declaredPeers.get())));
        Optional<WatchOwner> owner = owners.read(facade, watch, state.get(), machine, peer);
        List<AnnotationMirror> declared = values.annotations(Watch.RULES);
        if (declared.isEmpty()) {
            DiagnosticAnchor.of(facade, watch, declaredRules.get()).report(diagnostics, DiagnosticCode.SG404,
                    "the watch of " + state.get() + " declares no rule");
        }
        List<RuleModel> rules = new ArrayList<>();
        for (AnnotationMirror rule : declared) {
            rule(facade, rule, machine, peer).ifPresent(rules::add);
        }
        if (peersOf.isEmpty() || owner.isEmpty() || rules.size() != declared.size()
                || diagnostics.errors() > before) {
            return Optional.empty();
        }
        return Optional.of(new WatchModel(state.get(), peer, peersOf.get(), owner.get(), rules));
    }

    /**
     * Whether the companion of {@code facade}, generated in the facade's package, can name the types it watches
     * {@code peer} with: the peer's entity and its two enums, which it writes in the key and the lambdas of the
     * watch. {@code SG509} otherwise, naming each type that package cannot access.
     */
    private boolean reachable(TypeElement facade, AnnotationMirror watch, MachineTypes peer) {
        PackageName packageName = ElementNames.packageOf(facade);
        Set<TypeName> inaccessible = new LinkedHashSet<>();
        for (TypeMirror type : List.of(peer.entity(), peer.states(), peer.transitions())) {
            inaccessible.addAll(Accessibility.inaccessible(type, packageName));
        }
        if (inaccessible.isEmpty()) {
            return true;
        }
        DiagnosticAnchor.of(facade, watch).report(diagnostics, DiagnosticCode.SG509, peer.facade().getQualifiedName()
                + " is watched with " + Accessibility.joinNames(inaccessible) + ", which "
                + packageName.describe() + ", where the companion of " + facade.getSimpleName()
                + " is generated, cannot access: make " + (inaccessible.size() == 1 ? "it" : "them") + " public");
        return false;
    }

    /**
     * One rule of a watch: exactly one of the four alternatives, and the transition of the machine it executes.
     * {@code SG508} when none or several are declared, since neither an unconditional rule nor a rule with two
     * meanings is a rule the model can hold.
     */
    private Optional<RuleModel> rule(TypeElement facade, AnnotationMirror rule, MachineTypes machine,
            MachineTypes peer) {
        int before = diagnostics.errors();
        Annotations.Values<When> declared = annotations.values(rule);
        Optional<AnnotationValue> declaredTransition = declared.find(When.TRANSITION);
        if (declaredTransition.isEmpty()) {
            // javac refuses a When that omits the transition it requires, and leaves that element out.
            return Optional.empty();
        }
        List<When> given = new ArrayList<>();
        for (When alternative : ALTERNATIVES) {
            if (!values(declared, alternative).isEmpty()) {
                given.add(alternative);
            }
        }
        if (given.size() != 1) {
            DiagnosticAnchor.of(facade, rule).report(diagnostics, DiagnosticCode.SG508, "a rule declares exactly one of"
                    + " condition, allIn, anyIn or noneIn; this one declares "
                    + (given.isEmpty() ? "none" : given.stream().map(When::memberName).toList()));
            return Optional.empty();
        }
        Optional<TransitionName> executed = TypedValues.transition(declaredTransition.get(), machine);
        When alternative = given.get(0);
        Optional<AnnotationValue> value = TypedValues.optional(declared, alternative,
                DiagnosticAnchor.of(facade, rule), diagnostics);
        if (executed.isEmpty() || value.isEmpty()) {
            return Optional.empty();
        }
        DiagnosticAnchor anchor = DiagnosticAnchor.of(facade, rule, value.get());
        Optional<RuleModel> read = alternative == When.CONDITION
                ? condition(value.get(), executed.get(), machine, peer, anchor)
                : filter(value.get(), executed.get(), alternative, peer);
        return diagnostics.errors() > before ? Optional.empty() : read;
    }

    /** A rule that asks a condition, resolved against the machine and the peer the pair names. */
    private Optional<RuleModel> condition(AnnotationValue value, TransitionName executed, MachineTypes machine,
            MachineTypes peer, DiagnosticAnchor anchor) {
        return TypedValues.symbol(value).flatMap((TypeMirror symbol) ->
                        symbols.resolve(symbol, Bindings.Role.CONDITION, machine, Optional.of(peer), anchor))
                .map((Binding condition) -> new RuleModel(RuleKind.CONDITION, Optional.empty(), Optional.of(condition),
                        executed));
    }

    /** A rule that filters the peers' states; the constant is read against the peer's own enum. */
    private Optional<RuleModel> filter(AnnotationValue value, TransitionName executed, When alternative,
            MachineTypes peer) {
        return TypedValues.state(value, peer).map((StateName state) ->
                new RuleModel(kind(alternative), Optional.of(state), Optional.empty(), executed));
    }

    /** The values of an array element of {@code rule}, and none when it does not declare that element at all. */
    private static List<AnnotationValue> values(Annotations.Values<When> rule, When element) {
        return rule.find(element).isEmpty() ? List.of() : rule.array(element);
    }

    private static RuleKind kind(When alternative) {
        return switch (alternative) {
            case ALL_IN -> RuleKind.ALL_IN;
            case ANY_IN -> RuleKind.ANY_IN;
            case NONE_IN -> RuleKind.NONE_IN;
            case CONDITION, TRANSITION -> throw new IllegalArgumentException(
                    alternative.memberName() + " is not a filter of a watch rule");
        };
    }
}
