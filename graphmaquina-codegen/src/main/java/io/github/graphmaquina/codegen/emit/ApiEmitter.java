package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.internal.GeneratedUnit;
import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.NonNull;

/**
 * Turns one resolved model into the compilation units of a generation: the vocabulary of every machine, the pair
 * vocabulary of every machine over each peer it declares, the references container of every host and the carrier
 * of the compilation itself. A peer is a machine of the model or one of the dependency peers given beside it: the
 * descriptors that the export indexes of the dependencies give the peers this compilation does not generate. The
 * vocabulary of such a peer is its producer's and is not emitted here.
 *
 * <p>The units are produced in the order the model is given: the bootstrap sorts the machines and the symbols, and
 * a machine's peers keep the order its declaration gives them, so two runs over the same sources emit the same
 * files with the same bytes. Two declarations that would claim one generated name are refused here, before anything
 * is written, rather than silently overwriting one another. So is a name a generated unit must write but cannot,
 * because a type this generator creates takes over its first segment inside that unit: a type nested in the unit,
 * or any top-level type generated in the unit's package, the unit included.</p>
 */
public final class ApiEmitter {

    private ApiEmitter() {
    }

    /**
     * The compilation units of {@code model}, whose machines may declare peers of {@code dependencyPeers}, ending with
     * the carrier of {@code compilationId}, which is emitted even when the model declares no machine and no symbol.
     *
     * @param reasonTypes the enum of the rejection reasons of every machine of {@code model}, by its facade
     * @throws CodegenException {@code SG608} if a declared peer is neither a machine of the model nor one of
     *     {@code dependencyPeers}, as {@link #unknownPeer} words it; {@code SG603} if two declarations claim one
     *     generated type, a machine's name does not normalize to a valid type name or a generated unit cannot name a
     *     type it must name
     * @throws NullPointerException if {@code reasonTypes} lacks a machine of {@code model}, which the message names
     */
    public static List<GeneratedSource> emit(@NonNull GenerationModel model,
            @NonNull Map<TypeName, TypeName> reasonTypes, @NonNull List<GraphDescriptor> dependencyPeers,
            @NonNull CompilationId compilationId) {
        Map<PackageName, Set<SimpleName>> generated = generatedTypes(model, dependencyPeers);
        Map<TypeName, Claim> claims = new LinkedHashMap<>();
        List<GeneratedSource> sources = new ArrayList<>();
        for (GraphDescriptor graph : model.graphs()) {
            String machine = Subject.Type.MACHINE.describe(graph.facade());
            TypeName reasons = Objects.requireNonNull(reasonTypes.get(graph.facade()),
                () -> "reasonTypes lacks " + machine);
            sources.add(claim(claims, MachineVocabularyEmitter.emit(graph, reasons, generated),
                new Claim(machine, Optional.of(graph.origin()))));
            for (GraphDescriptor peer : peers(model, dependencyPeers, graph)) {
                sources.add(claim(claims, WatchVocabularyEmitter.emit(graph, peer, generated),
                    new Claim(Subject.Type.PEER.describeDeclared(SpelledName.of(peer.facade()), graph.facade()),
                        Optional.of(graph.origin()))));
            }
        }
        for (GeneratedSource container : SymbolEmitter.emit(model.symbols(), generated)) {
            sources.add(claim(claims, container,
                new Claim("the exported members of " + container.qualifiedName(), Optional.empty())));
        }
        sources.add(CompilationMarkerEmitter.emit(compilationId));
        return List.copyOf(sources);
    }

    /**
     * The annotations {@code model} generates without dependency peers, as
     * {@link #annotationTypes(GenerationModel, List)} lists them.
     */
    public static List<TypeName> annotationTypes(@NonNull GenerationModel model) {
        return annotationTypes(model, List.of());
    }

    /**
     * The canonical names of every annotation {@code model} generates, its machines' peers resolved among its own
     * machines and {@code dependencyPeers}, nested types and repeatable containers alike, in the order the files
     * declare them. Symbol types and the compilation carrier are not annotations and are not listed.
     *
     * @throws CodegenException {@code SG608} if a declared peer is neither a machine of the model nor one of
     *     {@code dependencyPeers}
     */
    public static List<TypeName> annotationTypes(@NonNull GenerationModel model,
            @NonNull List<GraphDescriptor> dependencyPeers) {
        List<TypeName> types = new ArrayList<>();
        for (GraphDescriptor graph : model.graphs()) {
            types.addAll(MachineVocabularyEmitter.annotationTypes(graph));
            for (GraphDescriptor peer : peers(model, dependencyPeers, graph)) {
                types.addAll(WatchVocabularyEmitter.annotationTypes(graph, peer));
            }
        }
        return List.copyOf(types);
    }

    /**
     * The simple names of the top-level types {@code model} generates, by the package each is generated in: the
     * vocabulary of every machine, the pair vocabulary of every machine over each peer it declares and the
     * references container of every host. Each of them is in scope inside every unit generated in its package.
     */
    private static Map<PackageName, Set<SimpleName>> generatedTypes(GenerationModel model,
            List<GraphDescriptor> dependencyPeers) {
        Map<PackageName, Set<SimpleName>> generated = new LinkedHashMap<>();
        for (GraphDescriptor graph : model.graphs()) {
            addGenerated(generated, MachineVocabularyEmitter.vocabularyName(graph));
            for (GraphDescriptor peer : peers(model, dependencyPeers, graph)) {
                addGenerated(generated, WatchVocabularyEmitter.vocabularyName(graph, peer));
            }
        }
        for (SymbolDescriptor symbol : model.symbols()) {
            addGenerated(generated, symbol.qualifiedName().declaringType());
        }
        return generated;
    }

    /** Records the top-level type {@code type} under its package. */
    private static void addGenerated(Map<PackageName, Set<SimpleName>> generated, TypeName type) {
        generated.computeIfAbsent(type.topLevelPackage(), (PackageName packageName) -> new LinkedHashSet<>())
                .add(type.simpleName());
    }

    /**
     * The refusal of the peer {@code peer} that {@code owner} declares when no descriptor of it is known: it is
     * neither a {@code @GenerateGraphApi} machine of this compilation nor a machine the export index of a dependency
     * describes. When the generator reads a request against the indexes of its dependencies, a peer that is a
     * {@code @GenerateGraphApi} machine a dependency carries without an index that lists it never gets here: it is
     * reported as that index, with {@code SG602}. The vocabulary of a pair needs the peer's own state enum, so such a
     * peer cannot be typed at all.
     *
     * @return {@code SG608} anchored at the owner, naming the peer
     */
    public static CodegenException unknownPeer(@NonNull TypeName peer, @NonNull GraphDescriptor owner) {
        return new CodegenException(DiagnosticCode.SG608,
            Subject.Type.PEER_MACHINE.describeDeclared(SpelledName.of(peer), owner.facade())
            + " is not a @GenerateGraphApi machine of this compilation or of a dependency export"
            + " index", owner.origin());
    }

    /**
     * The machines {@code graph} declares as peers, each one found by its facade among the machines of
     * {@code model} first and among {@code dependencyPeers} then.
     *
     * @throws CodegenException {@link #unknownPeer} for a peer found in neither
     */
    private static List<GraphDescriptor> peers(GenerationModel model, List<GraphDescriptor> dependencyPeers,
            GraphDescriptor graph) {
        List<GraphDescriptor> peers = new ArrayList<>();
        for (TypeName peer : graph.peers()) {
            peers.add(Stream.concat(model.graphs().stream(), dependencyPeers.stream())
                    .filter((GraphDescriptor candidate) -> candidate.facade().equals(peer))
                    .findFirst().orElseThrow(() -> unknownPeer(peer, graph)));
        }
        return peers;
    }

    /**
     * Returns {@code source} after recording that {@code claim} generates it, refusing a generated name two
     * declarations would claim. The failure is anchored at the first declaration that has an origin.
     *
     * @throws CodegenException {@code SG603} naming both declarations
     */
    private static GeneratedSource claim(Map<TypeName, Claim> claims, GeneratedSource source, Claim claim) {
        Claim previous = claims.putIfAbsent(source.qualifiedName(), claim);
        if (previous == null) {
            return source;
        }
        String message = Subject.Type.GENERATED_TYPE.describeClaimed(source.qualifiedName())
            + previous.declaration() + " and by " + claim.declaration();
        Optional<SourceLocation> origin = previous.origin().or(claim::origin);
        throw origin.map(location -> new CodegenException(DiagnosticCode.SG603, message, location))
                .orElseGet(() -> new CodegenException(DiagnosticCode.SG603, message));
    }

    /**
     * What each simple name taken by a type of this generator means inside the unit {@code simpleName} generated in
     * {@code packageName}: the types {@code nested} in the unit first, since they shadow everything else, then every
     * top-level type generated in that package, the unit itself included.
     *
     * @param generated the simple names of the top-level types generated in each package
     */
    static Map<SimpleName, String> meaningDescriptions(SimpleName simpleName, PackageName packageName,
            Collection<SimpleName> nested, Map<PackageName, Set<SimpleName>> generated) {
        Map<SimpleName, String> meaningDescriptions = new LinkedHashMap<>();
        for (SimpleName type : nested) {
            meaningDescriptions.put(type, "its own nested type " + simpleName + '.' + type);
        }
        for (SimpleName type : generated.getOrDefault(packageName, Set.of())) {
            meaningDescriptions.putIfAbsent(type, Subject.Type.TYPE.describe(packageName.type(type))
                + " generated in " + packageName.describe());
        }
        return meaningDescriptions;
    }

    /**
     * Refuses {@code name}, which a generated unit must write, when {@code meaningDescriptions} gives its first
     * segment a meaning inside the unit. A nested type there shadows a type of that name (JLS 6.4.1) and obscures a
     * package of that name, and a top-level type of the unit's package obscures a package of that name (JLS 6.4.2);
     * no qualified spelling in the body of the unit, where every name is written, reaches past either. Only a type
     * of the unnamed package, which nothing can qualify, or a package whose first segment is such a name, can be
     * taken over this way.
     *
     * @param unit what the generated unit is
     * @param unitName the simple name of that unit
     * @param meaningDescriptions what each simple name taken by a type of this generator means inside the unit, as
     *     {@link #meaningDescriptions} gives it
     * @param description what {@code name} is, as a diagnostic names it
     * @param name the name the unit writes, qualified or, for a type of the unnamed package, simple
     * @param origin the declaration the refusal is anchored at
     * @throws CodegenException {@code SG603} anchored at {@code origin}
     */
    static void requireNameable(Subject.Type unit, SimpleName unitName, Map<SimpleName, String> meaningDescriptions,
            String description, TypeName name, SourceLocation origin) {
        SimpleName first = name.firstSegment();
        String meaning = meaningDescriptions.get(first);
        if (meaning != null) {
            throw new CodegenException(DiagnosticCode.SG603,
                new GeneratedUnit(unit.describe(unitName)).describeUnnameable(description) + "inside it, " + first
                + " means " + meaning, origin);
        }
    }

    /** One declaration that generates a type: how to name it in a diagnostic and where it was read. */
    private record Claim(String declaration, Optional<SourceLocation> origin) {
    }
}
