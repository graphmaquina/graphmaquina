package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.annotation.GraphPeers;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.emit.ApiEmitter;
import io.github.graphmaquina.codegen.internal.GeneratedUnit;
import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MachineParameter;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.lang.model.element.ElementKind;
import lombok.NonNull;

/**
 * Specializes one machine, the facade marked {@code @GenerateGraphApi}, to the {@code Machine<E, S, T>} it
 * ultimately extends. The supertype chain is walked by declaration identity, substituting each type argument into
 * the parameters the supertype declares, so a generic base contributes its specialization whether it is an original
 * source or a classpath binary. The enum of the machine's rejection reasons is the one the facade's marker names. The
 * facade's kind is not checked here, so a class facade is specialized like an interface, and refused like one with
 * {@code SG601} when it does not extend {@code Machine}; the annotation processor is what refuses a class facade that
 * does, with {@code SG502}.
 */
public final class MachineHeaders {

    /** Why a facade or a set is a top-level interface, which ends the refusal of one that is not. */
    public static final String COMPANION_PLACE_RULE = ": the generated companion lives next to it in the package";

    /** What a refusal says, after its subject, of a facade or a set that is nested or local. */
    static final String NESTED_FACADE_STATEMENT = " must be a top-level interface" + COMPANION_PLACE_RULE;

    /** The package that holds every package of the StateGraph types a generated source writes by qualified name. */
    static final PackageName STATEGRAPH_PACKAGE = new PackageName("io.github.graphmaquina");

    private static final TypeName GRAPH_PEERS = TypeName.of(GraphPeers.class);
    /** The packages of the StateGraph and JDK types every vocabulary writes by qualified name. */
    private static final List<PackageName> VOCABULARY_PACKAGES = List.of(STATEGRAPH_PACKAGE, PackageName.JAVA_LANG);

    private MachineHeaders() {
    }

    /** Says that {@code facade}, a facade or a set that is nested or local, must be top-level, and why. */
    public static String describeNestedFacade(@NonNull SimpleName facade) {
        return facade + NESTED_FACADE_STATEMENT;
    }

    /** Says that {@code owner} declares {@code peer} twice as its peer. */
    public static String describeRepeatedPeer(@NonNull TypeName peer, @NonNull SpelledName owner) {
        return peer + " is declared twice as a peer of " + owner;
    }

    /**
     * Resolves the entity, the state enum, the transition enum, the constants of both and the declared peers
     * of {@code facade}. The vocabulary generated for it is a top-level type of the facade's package that names
     * the facade, both enums and the enum of its rejection reasons, so a generic facade, or a facade or enum that
     * package cannot access, is refused with {@code SG601}, and so is a facade whose marker names no enum of rejection
     * reasons. A type of that package, or a public type of {@code java.lang}, named like the first segment
     * of a qualified name the vocabulary writes would obscure it there, which is refused with {@code SG603}; the
     * types generated in that package are checked by the emitters. {@code facade} names the declaration
     * {@link DeclarationIndex#find(TypeName)} finds by it.
     */
    public static GraphDescriptor resolve(@NonNull DeclarationIndex index, @NonNull TypeName facade) {
        return resolveDeclaration(index, index.find(facade).orElseThrow(() -> new CodegenException(
                DiagnosticCode.SG601, Subject.Type.MACHINE_INTERFACE.describe(facade) + " is not declared"))).graph();
    }

    /**
     * {@link #resolve(DeclarationIndex, TypeName)} for the declaration {@code header} itself, which a type of the other
     * package of its canonical name, named or unnamed, cannot stand in for. The entity and the enums are the types the
     * type arguments of {@code Machine} name where they are spelled, as the header spelling each resolves it, the enum
     * of its rejection reasons the type the class literal of {@code @GenerateGraphApi} names, and the peers the types
     * the class literals of {@code @GraphPeers} name; a name no header resolves is unresolved, and a peer named twice is
     * refused with {@code SG608}.
     */
    static Resolved resolveDeclaration(DeclarationIndex index, TypeHeader header) {
        TypeName facade = header.canonicalName();
        SourceLocation origin = header.origin().orElseThrow(() -> new CodegenException(DiagnosticCode.SG601,
                header.describeNotOriginal(Subject.Type.MACHINE_INTERFACE)));
        if (!header.typeParameters().isEmpty()) {
            // The vocabulary names its machine by a class literal, and a raw literal of a generic type is not a
            // Class<? extends Machine<?, ?, ?>>, so nothing generated for such a facade could compile.
            throw new CodegenException(DiagnosticCode.SG601,
                    Subject.Type.MACHINE.describe(facade) + " declares the type parameters <"
                    + header.typeParameters().stream().map(TypeParameterName::value)
                            .collect(Collectors.joining(", "))
                    + ">; a @GenerateGraphApi machine cannot be generic",
                    origin);
        }
        PackageName packageName = header.scope().packageName();
        requireAccessible(index, Subject.Type.MACHINE_INTERFACE.describe(facade), header, packageName, origin);

        Binding binding = specialization(index, header, new Binding(Map.of(), Map.of()),
                        Collections.newSetFromMap(new IdentityHashMap<>()), new ArrayList<>())
                .orElseThrow(() -> new CodegenException(DiagnosticCode.SG601,
                        facade + " does not extend " + SharedTypeNames.MACHINE, origin));
        TypeUse.Declared entity = declared(binding, MachineParameter.ENTITY, facade, origin);
        TypeUse.Declared state = declared(binding, MachineParameter.STATE, facade, origin);

        if (binding.type(key(MachineParameter.ENTITY)).isEmpty()) {
            throw unresolved(new Subject.PassedType(MachineParameter.ENTITY).describe(entity.render(), facade), origin);
        }
        TypeHeader stateHeader = enumType(binding, MachineParameter.STATE, state, facade, origin);
        TypeUse.Declared transition = declared(binding, MachineParameter.TRANSITION, facade, origin);
        TypeHeader transitionHeader = enumType(binding, MachineParameter.TRANSITION, transition, facade, origin);
        if (transitionHeader == stateHeader) {
            throw new CodegenException(DiagnosticCode.SG601,
                    Subject.Type.MACHINE.describe(facade) + " uses " + stateHeader.canonicalName()
                    + " as both its state type and its transition type; states and transitions require distinct"
                    + " enum types", origin);
        }
        requireAccessible(index, new Subject.PassedType(MachineParameter.STATE)
                .describe(RenderedType.of(stateHeader.canonicalName()), facade), stateHeader, packageName, origin);
        requireAccessible(index, new Subject.PassedType(MachineParameter.TRANSITION)
                .describe(RenderedType.of(transitionHeader.canonicalName()), facade), transitionHeader, packageName,
                origin);
        TypeHeader reasons = reasons(index, header, origin);
        requireUnobscured(index, packageName,
                Subject.Type.VOCABULARY.describeGenerated(Subject.Type.MACHINE, facade, packageName),
                qualifiedNames(index, List.of(header, stateHeader, transitionHeader, reasons)), origin);
        List<TypeHeader> peers = peers(index, header, origin);
        return new Resolved(new GraphDescriptor(header.canonicalName(), header.scope().packageName(), entity.render(),
                stateHeader.canonicalName(), constants(stateHeader, StateName::new), transitionHeader.canonicalName(),
                constants(transitionHeader, TransitionName::new),
                peers.stream().map(TypeHeader::canonicalName).toList(), origin),
                header, stateHeader, transitionHeader, reasons, peers);
    }

    /**
     * The enum that the {@code @GenerateGraphApi} of {@code header} names for the rejection reasons of its machine. That
     * it implements {@code RejectionReason} is not checked here: javac refuses one that does not, on the bound of the
     * marker's element.
     *
     * @throws CodegenException {@code SG601} at the marker if it names no type, if no header resolves the one it names,
     *     or if that is no enum or the package of the machine cannot access it
     */
    private static TypeHeader reasons(DeclarationIndex index, TypeHeader header, SourceLocation origin) {
        TypeName facade = header.canonicalName();
        Optional<TypeHeader.Marker> marker = header.markers().stream()
                .filter((TypeHeader.Marker written) ->
                        index.marksInHeader(header, written, Bootstrap.GENERATE_GRAPH_API))
                .findFirst();
        SourceLocation markerOrigin = marker.flatMap(TypeHeader.Marker::origin).orElse(origin);
        SpelledName literal = marker.stream()
                .flatMap((TypeHeader.Marker written) -> written.classLiterals().stream())
                .findFirst()
                .orElseThrow(() -> new CodegenException(DiagnosticCode.SG601, Subject.Type.MACHINE.describe(facade)
                        + " names no enum of rejection reasons: write @GenerateGraphApi(reasons = ...)",
                        markerOrigin));
        TypeHeader reasons = index.resolveInHeader(header, literal).orElseThrow(() ->
                unresolved(Subject.Type.REASON_ENUM.describeDeclared(literal, facade), markerOrigin));
        String description =
                Subject.Type.REASON_ENUM.describeDeclared(SpelledName.of(reasons.canonicalName()), facade);
        requireEnum(reasons, description, markerOrigin);
        requireAccessible(index, description, reasons, header.scope().packageName(), markerOrigin);
        return reasons;
    }

    /** The constants of the enum {@code type}, each made what {@code fromText} makes of its text. */
    static <N> List<N> constants(TypeHeader type, Function<String, N> fromText) {
        return type.constants().stream().map(MemberName::value).map(fromText).toList();
    }

    /**
     * Refuses a peer whose pair vocabulary its owner's package could not compile, as {@link #requireNameablePeer}
     * words it. A peer is the type its class literal names. A declared peer that is none of {@code machines} is left
     * to {@link DependencyPeers#resolve}, which resolves it against the export indexes of the dependencies, checks
     * the descriptor it takes from one against the class files and applies the same two rules to it, or refuses it,
     * with {@code SG602} when it is a {@code @GenerateGraphApi} machine a dependency carries without an index that
     * lists it and with {@code SG608} otherwise, unless one of {@code machines} shares its canonical name: the
     * emitter, which matches peers by name, would take that machine for it, so it is refused here, in the words of
     * {@link ApiEmitter#unknownPeer}.
     *
     * @throws CodegenException {@code SG608} anchored at the owner, naming the declaration it cannot access or the
     *     peer that no machine of this compilation is though one shares its name; {@code SG603} naming a type of the
     *     owner's package or of {@code java.lang} that obscures a package the vocabulary names
     */
    static void requireWatchablePeers(@NonNull DeclarationIndex index, @NonNull List<Resolved> machines) {
        for (Resolved owner : machines) {
            for (TypeHeader peerType : owner.peers()) {
                TypeName peer = peerType.canonicalName();
                Optional<Resolved> watched = machines.stream()
                        .filter((Resolved machine) -> machine.facade() == peerType)
                        .findFirst();
                if (watched.isEmpty()) {
                    if (machines.stream().anyMatch((Resolved machine) -> machine.graph().facade().equals(peer))) {
                        throw ApiEmitter.unknownPeer(peer, owner.graph());
                    }
                    continue;
                }
                requireNameablePeer(index, owner, watched.get().facade(), watched.get().state());
            }
        }
    }

    /**
     * Refuses the peer {@code peerFacade} of {@code owner}, whose state enum is {@code peerState}, when the pair
     * vocabulary generated in the owner's package could not compile there. That vocabulary names the peer machine and
     * its state enum, so both must be accessible there, and no type of that package or of {@code java.lang} may be
     * named like the first segment of a qualified name it writes. The peer is a machine of this compilation or, read
     * from the classpath, one of a dependency.
     *
     * @throws CodegenException {@code SG608} anchored at the owner, naming the declaration it cannot access;
     *     {@code SG603} naming a type of the owner's package or of {@code java.lang} that obscures a package the
     *     vocabulary names
     */
    static void requireNameablePeer(@NonNull DeclarationIndex index, @NonNull Resolved owner,
            @NonNull TypeHeader peerFacade, @NonNull TypeHeader peerState) {
        GraphDescriptor graph = owner.graph();
        TypeName peer = peerFacade.canonicalName();
        for (TypeHeader named : List.of(peerFacade, peerState)) {
            Optional<String> reason = index.inaccessibilityReason(named, graph.packageName());
            if (reason.isPresent()) {
                throw new CodegenException(DiagnosticCode.SG608,
                        Subject.Type.PEER_MACHINE.describeDeclared(SpelledName.of(peer), graph.facade())
                        + " cannot be named from "
                        + graph.packageName().describe() + ", where its pair vocabulary is generated: "
                        + reason.get(), graph.origin());
            }
        }
        requireUnobscured(index, graph.packageName(), Subject.Type.PAIR_VOCABULARY.describeGenerated(
                graph.facade(), SpelledName.of(peer), graph.packageName()),
                qualifiedNames(index, List.of(owner.facade(), peerFacade, owner.state(), owner.transition(),
                        peerState)), graph.origin());
    }

    /**
     * The state enum and the transition enum that {@code facade} passes to the {@code Machine<E, S, T>} it ultimately
     * extends, an original source or a classpath binary, walked as {@link #resolveDeclaration} walks it. Empty when it
     * does not extend {@code Machine}, or when the type it passes as either enum cannot be resolved or is no enum.
     */
    static Optional<Enums> enumsOf(@NonNull DeclarationIndex index, @NonNull TypeHeader facade) {
        Optional<Binding> binding = specialization(index, facade, new Binding(Map.of(), Map.of()),
                Collections.newSetFromMap(new IdentityHashMap<>()), new ArrayList<>());
        Optional<TypeHeader> state = binding.flatMap((Binding bound) -> bound.type(key(MachineParameter.STATE)))
                .filter((TypeHeader type) -> type.kind() == ElementKind.ENUM);
        Optional<TypeHeader> transition = binding
                .flatMap((Binding bound) -> bound.type(key(MachineParameter.TRANSITION)))
                .filter((TypeHeader type) -> type.kind() == ElementKind.ENUM);
        return state.flatMap((TypeHeader stateType) -> transition.map((TypeHeader transitionType) ->
                new Enums(stateType, transitionType)));
    }

    /**
     * The first type that {@code facade} passes to the {@code Machine<E, S, T>} it ultimately extends, walked as
     * {@link #enumsOf} walks it, as its state enum and then as its transition enum, by a declared type that no header
     * resolves: a type this classpath does not declare, such as one of a jar it leaves out. It is named by its role
     * and spelled as the header spells it, such as {@code the state type pay.PaymentStatus}. Empty when the facade
     * does not extend {@code Machine}, and when each of those two arguments names a type a header resolves or is no
     * declared type, such as a type variable.
     */
    static Optional<String> describeUndeclaredEnum(@NonNull DeclarationIndex index, @NonNull TypeHeader facade) {
        return specialization(index, facade, new Binding(Map.of(), Map.of()),
                        Collections.newSetFromMap(new IdentityHashMap<>()), new ArrayList<>())
                .flatMap((Binding bound) -> undeclared(bound, MachineParameter.STATE)
                        .or(() -> undeclared(bound, MachineParameter.TRANSITION)));
    }

    /**
     * The first supertype of {@code facade} that no header resolves, walked as {@link #enumsOf} walks the supertypes,
     * when none that a header resolves takes it to {@code Machine}: a type this classpath does not declare, such as
     * one of a jar it leaves out. It is named by the type it names, without the type arguments javac spells into the
     * name of a type it cannot resolve, such as {@code pay.Base}. Empty when the facade reaches {@code Machine}, raw
     * or not, and when every supertype it has resolves.
     */
    static Optional<TypeName> undeclaredSupertype(@NonNull DeclarationIndex index, @NonNull TypeHeader facade) {
        List<TypeUse.Declared> skipped = new ArrayList<>();
        Optional<Binding> binding = specialization(index, facade, new Binding(Map.of(), Map.of()),
                Collections.newSetFromMap(new IdentityHashMap<>()), skipped);
        return binding.isPresent()
                ? Optional.empty()
                : skipped.stream().findFirst().map((TypeUse.Declared supertype) -> typeName(supertype.name()));
    }

    /** {@code spelled} without the type arguments javac spells into the name of a type it cannot resolve. */
    private static TypeName typeName(SpelledName spelled) {
        int arguments = spelled.value().indexOf('<');
        return arguments < 0 ? spelled.canonical() : new TypeName(spelled.value().substring(0, arguments));
    }

    /** The type bound to {@code parameter}, if a declared type no header resolves. */
    private static Optional<String> undeclared(Binding binding, MachineParameter parameter) {
        return binding.argument(key(parameter))
                .filter((TypeUse argument) ->
                        argument instanceof TypeUse.Declared && binding.type(key(parameter)).isEmpty())
                .map((TypeUse argument) -> new Subject.PassedType(parameter).describe(argument.render()));
    }

    /** The key {@code parameter} is bound under. */
    private static TypeParameterKey key(MachineParameter parameter) {
        return new TypeParameterKey(new TypeParameterKey.OfType(SharedTypeNames.MACHINE), parameter.position());
    }

    /**
     * The qualified names a vocabulary writes: the packages of the StateGraph and JDK types it names, then the
     * canonical name of every one of {@code declarations} that belongs to a named package. A declaration of the
     * unnamed package is written by its canonical name too, whose first segment names its top-level type there
     * rather than a package.
     */
    private static List<SpelledName> qualifiedNames(DeclarationIndex index, List<TypeHeader> declarations) {
        List<SpelledName> names = new ArrayList<>();
        for (PackageName named : VOCABULARY_PACKAGES) {
            names.add(new SpelledName(named.value()));
        }
        for (TypeHeader declaration : declarations) {
            if (!index.packageOf(declaration).isUnnamed()) {
                names.add(SpelledName.of(declaration.canonicalName()));
            }
        }
        return names;
    }

    /** Refuses {@code type}, which the vocabulary generated in {@code packageName} names, when it cannot access it. */
    private static void requireAccessible(DeclarationIndex index, String description, TypeHeader type,
            PackageName packageName, SourceLocation origin) {
        Optional<String> reason = index.inaccessibilityReason(type, packageName);
        if (reason.isPresent()) {
            throw new CodegenException(DiagnosticCode.SG601,
                    description + " is not accessible to the vocabulary generated in "
                    + packageName.describe() + ": " + reason.get(), origin);
        }
    }

    /**
     * Refuses the first of {@code names}, which {@code unit}, generated in {@code packageName}, must write, that a type
     * in scope there obscures.
     *
     * @throws CodegenException {@code SG603} naming the generated type and the one that obscures, anchored at
     *     {@code origin}
     */
    static void requireUnobscured(DeclarationIndex index, PackageName packageName, GeneratedUnit unit,
            List<SpelledName> names, SourceLocation origin) {
        for (SpelledName name : names) {
            Optional<String> reason = index.obscurityReason(name, packageName);
            if (reason.isPresent()) {
                throw new CodegenException(DiagnosticCode.SG603,
                        unit.describeUnnameable(name.value()) + reason.get(), origin);
            }
        }
    }

    /**
     * Walks the supertypes of {@code header} under {@code binding} until {@code Machine} is reached and returns
     * what is bound to its own parameters. Supertypes that cannot be resolved are skipped, each added to
     * {@code skipped} in the order the walk meets it: only the chain that actually reaches {@code Machine} has to be
     * resolvable. {@code visited} holds the types walked so far by identity, since a type of a named package and a
     * type of the unnamed package can share a canonical name.
     */
    private static Optional<Binding> specialization(DeclarationIndex index, TypeHeader header, Binding binding,
            Set<TypeHeader> visited, List<TypeUse.Declared> skipped) {
        if (!visited.add(header)) {
            return Optional.empty();
        }
        for (TypeUse supertype : header.supertypes()) {
            if (!(supertype instanceof TypeUse.Declared declared)) {
                continue;
            }
            Optional<TypeHeader> resolved = index.resolveInHeader(header, declared.name());
            if (resolved.isEmpty()) {
                skipped.add(declared);
                continue;
            }
            TypeHeader superHeader = resolved.get();
            Binding bound = bind(index, header, superHeader, declared, binding);
            if (SharedTypeNames.MACHINE.equals(superHeader.canonicalName())) {
                return Optional.of(bound);
            }
            Optional<Binding> found = specialization(index, superHeader, bound, visited, skipped);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    /**
     * Binds the parameters a supertype declares to the arguments its use spells, under {@code binding}, and each of
     * them to the type its argument names: the type the header of {@code header} resolves a spelled name to, that of a
     * member type which hides the type variable it is spelled like included, or the type bound to the type variable it
     * spells.
     */
    private static Binding bind(DeclarationIndex index, TypeHeader header, TypeHeader superHeader,
            TypeUse.Declared supertype, Binding binding) {
        Map<TypeParameterKey, TypeUse> bound = new LinkedHashMap<>();
        Map<TypeParameterKey, TypeHeader> types = new LinkedHashMap<>();
        List<TypeUse> arguments = supertype.arguments();
        int declared = Math.min(superHeader.typeParameters().size(), arguments.size());
        for (int position = 0; position < declared; position++) {
            TypeParameterKey parameter = superHeader.parameterKey(position);
            TypeUse argument = arguments.get(position);
            TypeUse canonical = index.canonicalizeInHeader(header, argument);
            bound.put(parameter, index.substitute(canonical, binding.arguments()));
            TypeUse named = argument instanceof TypeUse.Declared ? argument : canonical;
            Optional<TypeHeader> type = named instanceof TypeUse.Declared spelled
                    ? index.resolveInHeader(header, spelled.name())
                    : named instanceof TypeUse.Variable variable
                            ? Optional.ofNullable(binding.types().get(variable.key()))
                            : Optional.empty();
            type.ifPresent((TypeHeader value) -> types.put(parameter, value));
        }
        return new Binding(bound, types);
    }

    /**
     * The types the class literals of the {@code @GraphPeers} of {@code header} name, in declaration order. A type
     * named twice, which is one declaration whatever the spelling of its literals, would generate the vocabulary of
     * one pair twice, so it is refused with the code the annotation processor reports it with.
     *
     * @throws CodegenException {@code SG601} naming a literal no header resolves; {@code SG608} naming a peer
     *     declared twice
     */
    private static List<TypeHeader> peers(DeclarationIndex index, TypeHeader header, SourceLocation origin) {
        List<TypeHeader> peers = new ArrayList<>();
        for (TypeHeader.Marker marker : header.markers()) {
            if (!index.marksInHeader(header, marker, GRAPH_PEERS)) {
                continue;
            }
            for (SpelledName literal : marker.classLiterals()) {
                TypeHeader peer = index.resolveInHeader(header, literal)
                        .orElseThrow(() -> unresolved(
                                Subject.Type.PEER_MACHINE.describeDeclared(literal, header.canonicalName()),
                                marker.origin().orElse(origin)));
                if (peers.stream().anyMatch((TypeHeader declared) -> declared == peer)) {
                    throw new CodegenException(DiagnosticCode.SG608,
                            describeRepeatedPeer(peer.canonicalName(), SpelledName.of(header.canonicalName())),
                            marker.origin().orElse(origin));
                }
                peers.add(peer);
            }
        }
        return peers;
    }

    private static TypeUse.Declared declared(Binding binding, MachineParameter parameter, TypeName facade,
            SourceLocation origin) {
        TypeUse use = binding.arguments().get(key(parameter));
        if (use instanceof TypeUse.Declared value) {
            return value;
        }
        throw new CodegenException(DiagnosticCode.SG601,
                new Subject.PassedType(parameter).describe() + " of " + facade + " is not a declared type"
                + (use == null ? "" : ": " + use.render()), origin);
    }

    /**
     * The enum that {@code facade} passes to {@code Machine} for {@code parameter}, which its type argument spells as
     * {@code spelled}.
     *
     * @throws CodegenException {@code SG601} if no header resolves the argument, or if the type it names is no enum
     */
    private static TypeHeader enumType(Binding binding, MachineParameter parameter, TypeUse.Declared spelled,
            TypeName facade, SourceLocation origin) {
        Subject.PassedType subject = new Subject.PassedType(parameter);
        TypeHeader type = binding.type(key(parameter))
                .orElseThrow(() -> unresolved(subject.describe(spelled.render(), facade), origin));
        requireEnum(type, subject.describe(RenderedType.of(type.canonicalName()), facade), origin);
        return type;
    }

    /** Refuses {@code type}, which {@code description} names, when it is no enum. */
    private static void requireEnum(TypeHeader type, String description, SourceLocation origin) {
        if (type.kind() != ElementKind.ENUM) {
            throw new CodegenException(DiagnosticCode.SG601, description + " is not an enum", origin);
        }
    }

    /** The refusal of the type {@code description} names, which no header resolves. */
    private static CodegenException unresolved(String description, SourceLocation origin) {
        return new CodegenException(DiagnosticCode.SG601, description + " is unresolved", origin);
    }

    /**
     * What one supertype's use binds to the type parameters that supertype declares: the canonicalized argument of
     * each, and the type each argument names, as the header that spells it resolves it, for every argument whose name
     * that header resolves.
     *
     * @param arguments the argument bound to each parameter, canonicalized and specialized
     * @param types the type the argument bound to each parameter names, for the arguments that name one
     */
    private record Binding(Map<TypeParameterKey, TypeUse> arguments, Map<TypeParameterKey, TypeHeader> types) {

        /** The type the argument bound to {@code parameter} names, empty when no header resolves it. */
        Optional<TypeHeader> type(TypeParameterKey parameter) {
            return Optional.ofNullable(types.get(parameter));
        }

        /** The argument bound to {@code parameter}, empty when the supertype's use spells none, as a raw type. */
        Optional<TypeUse> argument(TypeParameterKey parameter) {
            return Optional.ofNullable(arguments.get(parameter));
        }
    }

    /**
     * The enums a facade passes to {@code Machine}, as {@link #enumsOf} finds them.
     *
     * @param state the state enum
     * @param transition the transition enum
     */
    record Enums(@NonNull TypeHeader state, @NonNull TypeHeader transition) {
    }

    /**
     * One machine as {@link #resolveDeclaration} resolved it, with the declarations it was resolved with, which a type
     * of the other package of the same canonical name, named or unnamed, cannot stand in for.
     *
     * @param graph the descriptor of the machine
     * @param facade the facade's own declaration
     * @param state the state enum
     * @param transition the transition enum
     * @param reasons the enum of its rejection reasons
     * @param peers the types the class literals of its {@code @GraphPeers} name, in declaration order
     */
    record Resolved(@NonNull GraphDescriptor graph, @NonNull TypeHeader facade, @NonNull TypeHeader state,
            @NonNull TypeHeader transition, @NonNull TypeHeader reasons, List<TypeHeader> peers) {

        /** Copies the list, so a resolved machine never reflects a later change of the list it was built from. */
        Resolved {
            peers = List.copyOf(peers);
        }
    }
}
