package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.annotation.GraphAction;
import io.github.graphmaquina.annotation.GraphBindings;
import io.github.graphmaquina.annotation.GraphCondition;
import io.github.graphmaquina.annotation.GraphGuard;
import io.github.graphmaquina.annotation.GraphHook;
import io.github.graphmaquina.annotation.GraphLookup;
import io.github.graphmaquina.annotation.GraphProperty;
import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.emit.SymbolNames;
import io.github.graphmaquina.codegen.internal.Origins;
import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.PropertyDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import lombok.NonNull;

/**
 * Discovers the members and properties the original sources export, one symbol per host and member name.
 *
 * <p>A host exports its own marked declarations; a host that also carries {@code @GraphBindings} exports the
 * marked declarations it inherits, from a source or a binary supertype, under its own name. Generated code calls a
 * static binding through the host, so a static method the host does not inherit is not exported through it: a
 * static method of an interface, which no type inherits, or one that the host or a superclass between hides with a
 * method of the same name and the same erased parameter types. Every marked method is kept as its own candidate, with
 * the type that declares it, the role that declaration spells and its own origin, or the host's for one read from a
 * binary. A property keeps only the first declaration of its logical name, the host's own before inherited ones, and
 * two the host declares itself are refused with {@code SG603}. Nothing here decides an override: the bootstrap cannot
 * see a source host from the binary task, so a role is never transferred onto a same-name local declaration and a
 * family is never rejected for mixing roles. Resolving overrides and effective signatures is the processor's work, once
 * javac has the real elements.</p>
 */
public final class ExportDeclarations {

    private static final TypeName BINDINGS = TypeName.of(GraphBindings.class);
    /**
     * What every references container writes by qualified name: the package of the StateGraph types, and the annotation
     * it carries.
     */
    private static final List<SpelledName> CONTAINER_NAMES = List.of(
            new SpelledName(MachineHeaders.STATEGRAPH_PACKAGE.value()),
            SpelledName.of(SharedTypeNames.SUPPRESS_WARNINGS));
    private static final Map<TypeName, SymbolKind> ROLES = roles();

    private ExportDeclarations() {
    }

    /**
     * Every symbol the original sources of {@code index} export, ordered by qualified name so that neither the
     * order of the files nor the order of a hash table can change the result. A host its references container
     * cannot name, because it is private or nested in a private type, is refused with {@code SG604}, and so is a
     * marker written in a local or anonymous class, on the class or on one of its members, which no references
     * container can name at all. A host is refused with {@code SG603} when a qualified name its container writes,
     * StateGraph's {@code io} package, {@code java.lang.SuppressWarnings} or, for a host of a named package, the host's
     * own name, starts with the simple name of a type the host's package declares or of a public type of
     * {@code java.lang}: inside the container that type obscures the package.
     */
    public static List<SymbolDescriptor> collect(@NonNull DeclarationIndex index) {
        List<TypeHeader> hosts = new ArrayList<>(index.sourceHeaders());
        hosts.sort(Comparator.comparing(TypeHeader::canonicalName));
        Map<TypeName, TypeHeader> containers = new LinkedHashMap<>();
        List<SymbolDescriptor> symbols = new ArrayList<>();
        for (TypeHeader host : hosts) {
            requireNoLocalMarker(index, host);
            List<SymbolDescriptor> exported = exports(index, host);
            if (exported.isEmpty()) {
                continue;
            }
            TypeName container = container(host);
            PackageName packageName = host.scope().packageName();
            Optional<String> inaccessible = index.inaccessibilityReason(host, packageName);
            if (inaccessible.isPresent()) {
                throw new CodegenException(DiagnosticCode.SG604, Subject.Type.HOST.describe(host.canonicalName())
                    + " is not accessible to its references container " + container + ": " + inaccessible.get(),
                    origin(host));
            }
            MachineHeaders.requireUnobscured(index, packageName, Subject.Type.REFERENCES_CONTAINER.describeGenerated(
                Subject.Type.HOST, host.canonicalName(), packageName), writtenNames(host), origin(host));
            TypeHeader previous = containers.putIfAbsent(container, host);
            if (previous != null) {
                throw sharedContainer(container, previous, host);
            }
            symbols.addAll(exported);
        }
        symbols.sort(Comparator.comparing(SymbolDescriptor::qualifiedName));
        return List.copyOf(symbols);
    }

    /** The qualified names that start with a package and the references container of {@code host} writes. */
    private static List<SpelledName> writtenNames(TypeHeader host) {
        List<SpelledName> names = new ArrayList<>(CONTAINER_NAMES);
        if (!host.scope().packageName().isUnnamed()) {
            names.add(SpelledName.of(host.canonicalName()));
        }
        return names;
    }

    /**
     * Refuses with {@code SG604} the first export marker, or {@code @GraphBindings}, written in a local or anonymous
     * class that {@code declaration} declares in its body: such a class has no canonical name, so it can be no host,
     * and the marker would otherwise export nothing without a word. An annotation whose name a member type of a class
     * between takes over is another annotation, and one below a class whose supertype the generator cannot resolve is
     * let through, as {@link DeclarationIndex#marksInLocalClass} tells.
     */
    private static void requireNoLocalMarker(DeclarationIndex index, TypeHeader declaration) {
        List<TypeName> markers = new ArrayList<>(ROLES.keySet());
        markers.add(BINDINGS);
        for (TypeHeader.LocalMarker local : declaration.localMarkers()) {
            TypeHeader.Marker marker = local.marker();
            for (TypeName annotationType : markers) {
                if (index.marksInLocalClass(declaration, local, annotationType)) {
                    throw new CodegenException(DiagnosticCode.SG604,
                        marker.describe() + " is written in a local"
                        + " or anonymous class of " + declaration.canonicalName() + ", which no references container"
                        + " can name, so it exports nothing: mark a member of a top-level or member class instead",
                        marker.origin().orElseGet(() -> origin(declaration)));
                }
            }
        }
    }

    /** The symbols of one host: its method families first, then its properties. */
    private static List<SymbolDescriptor> exports(DeclarationIndex index, TypeHeader host) {
        Map<MemberName, List<Declaration>> methods = new LinkedHashMap<>();
        Map<MemberName, Declaration> properties = new LinkedHashMap<>();
        for (Declaration declaration : declarations(index, host)) {
            if (declaration.role() != SymbolKind.PROPERTY) {
                methods.computeIfAbsent(declaration.member().name(), name -> new ArrayList<>())
                        .add(declaration);
                continue;
            }
            MemberName logicalName = logicalName(declaration);
            Declaration previous = properties.putIfAbsent(logicalName, declaration);
            if (previous != null && previous.local() && declaration.local()) {
                throw duplicateProperty(host, logicalName, previous, declaration);
            }
        }
        List<SymbolDescriptor> exported = new ArrayList<>();
        for (Map.Entry<MemberName, List<Declaration>> method : methods.entrySet()) {
            if (properties.containsKey(method.getKey())) {
                throw sharedSymbol(host, method.getKey());
            }
            exported.add(method(index, host, method.getKey(), method.getValue()));
        }
        for (Map.Entry<MemberName, Declaration> property : properties.entrySet()) {
            exported.add(property(host, property.getKey(), property.getValue()));
        }
        if (exported.isEmpty()) {
            return exported;
        }
        requireDistinctNames(host, exported);
        return exported;
    }

    /**
     * Refuses a symbol of {@code host} whose simple name is the one of its references container, or whose qualified
     * name an earlier symbol of {@code exported} already claims.
     *
     * @throws CodegenException {@code SG603} naming the symbol and what it collides with
     */
    private static void requireDistinctNames(TypeHeader host, List<SymbolDescriptor> exported) {
        Map<TypeName, SymbolDescriptor> names = new LinkedHashMap<>();
        TypeName container = container(host);
        for (SymbolDescriptor symbol : exported) {
            if (symbol.qualifiedName().simpleName().equals(container.simpleName())) {
                throw new CodegenException(DiagnosticCode.SG603,
                    Subject.Member.MEMBER.describe(symbol.member(), host.canonicalName()) + " at "
                    + Origins.describe(symbol.origin()) + " normalizes to its own references container " + container
                    + " generated for " + host.canonicalName() + " at " + Origins.describe(origin(host)),
                    symbol.origin());
            }
            SymbolDescriptor previous = names.putIfAbsent(symbol.qualifiedName(), symbol);
            if (previous != null) {
                throw new CodegenException(DiagnosticCode.SG603,
                    Subject.Type.GENERATED_SYMBOL.describeClaimed(symbol.qualifiedName())
                    + Origins.describe(previous) + " and " + Origins.describe(symbol), symbol.origin());
            }
        }
    }

    /**
     * The marked declarations {@code host} exports, its own first and, when it carries {@code @GraphBindings},
     * the inherited ones in the order its hierarchy declares them, without the static methods it does not inherit,
     * as {@link #inherits} tells them. A declaration reached twice through a diamond is kept once; that deduplication
     * is not a second local declaration. The hierarchy can hold two types of one canonical name, a type of a named
     * package and a type of the unnamed package. The declarations of each are exported, but a member both declare with
     * one name and with parameter types of the same canonical names is kept once, as the type met first declares it.
     */
    private static List<Declaration> declarations(DeclarationIndex index, TypeHeader host) {
        List<Declaration> declarations = new ArrayList<>();
        Set<Signature> signatures = new LinkedHashSet<>();
        declare(index, host, host, true, declarations, signatures, List.of());
        if (host.markers().stream()
                .anyMatch((TypeHeader.Marker marker) -> index.marksInHeader(host, marker, BINDINGS))) {
            List<TypeHeader> superclasses = superclasses(index, host);
            for (TypeHeader ancestor : ancestors(index, host)) {
                declare(index, host, ancestor, false, declarations, signatures, superclasses);
            }
        }
        return declarations;
    }

    private static void declare(DeclarationIndex index, TypeHeader host, TypeHeader declaring, boolean local,
            List<Declaration> declarations, Set<Signature> signatures, List<TypeHeader> superclasses) {
        for (TypeHeader.Member member : declaring.members()) {
            if (!local && !inherits(index, declaring, member, superclasses)) {
                continue;
            }
            Optional<SymbolKind> role = role(index, host, declaring, member);
            if (role.isPresent() && signatures.add(signature(index, declaring, member))) {
                declarations.add(new Declaration(declaring, member, role.get(), local));
            }
        }
    }

    /** The one role {@code member} spells, or empty when it spells none; two roles are a contradiction. */
    private static Optional<SymbolKind> role(DeclarationIndex index, TypeHeader host, TypeHeader declaring,
            TypeHeader.Member member) {
        List<SymbolKind> declared = new ArrayList<>();
        for (TypeHeader.Marker marker : member.markers()) {
            for (Map.Entry<TypeName, SymbolKind> role : ROLES.entrySet()) {
                if (!declared.contains(role.getValue()) && index.marks(declaring, marker, role.getKey())) {
                    declared.add(role.getValue());
                }
            }
        }
        if (declared.size() > 1) {
            throw new CodegenException(DiagnosticCode.SG604,
                    Subject.Member.MEMBER.describe(member.name(), declaring.canonicalName())
                    + " declares more than one graph role: "
                    + String.join(" and ", declared.stream().map(SymbolKind::name).sorted().toList()),
                    member.origin().orElseGet(() -> origin(host)));
        }
        return declared.isEmpty() ? Optional.empty() : Optional.of(declared.get(0));
    }

    /**
     * Whether the host whose superclass chain {@code superclasses} is, nearest first and the host included, inherits
     * {@code member} of its supertype {@code declaring}, as far as the headers tell. An instance member is inherited,
     * or overridden by a member that keeps its role. A static method is not inherited when an interface declares it,
     * since neither a class nor an interface inherits a static method of an interface, nor when a type of the chain
     * below {@code declaring} declares a method of its name whose parameter types have the same erasures, which hides
     * it. A parameter whose erasure a header does not tell, a type variable, matches none, so such a method is still
     * exported and the processor, which knows its bounds, refuses it if it is hidden.
     */
    private static boolean inherits(DeclarationIndex index, TypeHeader declaring, TypeHeader.Member member,
            List<TypeHeader> superclasses) {
        if (member.kind() != ElementKind.METHOD || !member.modifiers().contains(Modifier.STATIC)) {
            return true;
        }
        if (declaring.kind() == ElementKind.INTERFACE) {
            return false;
        }
        List<Optional<RenderedType>> erasures = erasures(index, declaring, member);
        for (TypeHeader below : superclasses) {
            if (below == declaring) {
                return true;
            }
            for (TypeHeader.Member other : below.members()) {
                if (other.kind() == ElementKind.METHOD && other.name().equals(member.name())
                        && sameKnownErasures(erasures, erasures(index, below, other))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** {@code host} and its superclasses, nearest first, as far as a header declares each of them. */
    private static List<TypeHeader> superclasses(DeclarationIndex index, TypeHeader host) {
        List<TypeHeader> chain = new ArrayList<>();
        Set<TypeHeader> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Optional<TypeHeader> current = Optional.of(host);
        while (current.isPresent() && visited.add(current.get())) {
            TypeHeader type = current.get();
            chain.add(type);
            current = type.supertypes().stream()
                    .filter((TypeUse supertype) -> supertype instanceof TypeUse.Declared)
                    .map((TypeUse supertype) -> index.resolveInHeader(type, ((TypeUse.Declared) supertype).name()))
                    .flatMap(Optional::stream)
                    .filter((TypeHeader supertype) -> supertype.kind() == ElementKind.CLASS)
                    .findFirst();
        }
        return chain;
    }

    /** The erasure of each parameter type of {@code member}, empty where a header does not tell it. */
    private static List<Optional<RenderedType>> erasures(DeclarationIndex index, TypeHeader declaring,
            TypeHeader.Member member) {
        List<Optional<RenderedType>> erasures = new ArrayList<>();
        for (TypeUse parameter : member.parameterTypes()) {
            erasures.add(erasure(index.canonicalize(declaring, parameter)));
        }
        return erasures;
    }

    /** The erasure of a canonical use: its class or primitive, with its array dimensions; empty for a variable. */
    private static Optional<RenderedType> erasure(TypeUse use) {
        return switch (use) {
            case TypeUse.Declared declared -> Optional.of(TypeUse.Declared.of(declared.name()).render());
            case TypeUse.Array array -> erasure(array.component()).map(RenderedType::array);
            case TypeUse.Primitive primitive -> Optional.of(primitive.render());
            case TypeUse.Variable variable -> Optional.empty();
            case TypeUse.Wildcard wildcard -> Optional.empty();
        };
    }

    /** Whether two parameter lists have the same length and the same erasures, every one of them known. */
    private static boolean sameKnownErasures(List<Optional<RenderedType>> first,
            List<Optional<RenderedType>> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int at = 0; at < first.size(); at++) {
            if (first.get(at).isEmpty() || !first.get(at).equals(second.get(at))) {
                return false;
            }
        }
        return true;
    }

    /**
     * The supertypes of {@code host}, nearest first, skipping the ones no header declares. Each is met once, and
     * told apart by identity from a type of the other package of its canonical name, named or unnamed.
     */
    private static List<TypeHeader> ancestors(DeclarationIndex index, TypeHeader host) {
        List<TypeHeader> ancestors = new ArrayList<>();
        Set<TypeHeader> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        visited.add(host);
        Deque<TypeHeader> pending = new ArrayDeque<>();
        pending.addLast(host);
        while (!pending.isEmpty()) {
            TypeHeader current = pending.removeFirst();
            for (TypeUse supertype : current.supertypes()) {
                if (!(supertype instanceof TypeUse.Declared declared)) {
                    continue;
                }
                Optional<TypeHeader> resolved = index.resolveInHeader(current, declared.name());
                if (resolved.isEmpty() || !visited.add(resolved.get())) {
                    continue;
                }
                ancestors.add(resolved.get());
                pending.addLast(resolved.get());
            }
        }
        return ancestors;
    }

    private static SymbolDescriptor method(DeclarationIndex index, TypeHeader host, MemberName member,
            List<Declaration> declarations) {
        List<MemberDescriptor> candidates = new ArrayList<>();
        Set<SymbolKind> kinds = EnumSet.noneOf(SymbolKind.class);
        for (Declaration declaration : declarations) {
            candidates.add(candidate(index, host, declaration));
            kinds.add(declaration.role());
        }
        return new SymbolDescriptor(qualifiedName(host, member, candidates.get(0).origin()), host.canonicalName(),
                member, kinds, candidates, Optional.empty(), candidates.get(0).origin());
    }

    /**
     * One candidate, typed as its declaration spells it, with every type name the index resolves replaced by its
     * canonical name. Type variables are kept, never substituted: the host's specialization is the processor's to
     * apply. A declaration read from a binary has no original source, so it is anchored at the host that exports it
     * while {@code declaringType} keeps its provenance.
     */
    private static MemberDescriptor candidate(DeclarationIndex index, TypeHeader host,
            Declaration declaration) {
        TypeHeader declaring = declaration.declaring();
        TypeHeader.Member member = declaration.member();
        List<RenderedType> parameterTypes = new ArrayList<>();
        for (TypeUse parameter : member.parameterTypes()) {
            parameterTypes.add(index.canonicalize(declaring, parameter).render());
        }
        return new MemberDescriptor(declaring.canonicalName(), member.name(), parameterTypes,
                index.canonicalize(declaring, member.type()).render(), declaration.role(),
                member.modifiers().contains(Modifier.STATIC),
                member.origin().orElseGet(() -> origin(host)));
    }

    /**
     * One property. A marked field exports the logical property of its own exact name; a marked getter exports
     * that reader. Which accessors actually exist is checked later, so a private field is metadata only.
     */
    private static SymbolDescriptor property(TypeHeader host, MemberName logicalName, Declaration declaration) {
        SourceLocation origin = declaration.member().origin().orElseGet(() -> origin(host));
        return new SymbolDescriptor(qualifiedName(host, logicalName, origin), host.canonicalName(), logicalName,
                Set.of(SymbolKind.PROPERTY), List.of(),
                Optional.of(new PropertyDescriptor(declaration.declaring().canonicalName(), logicalName,
                        declaration.member().name(), isGetter(declaration), origin)),
                origin);
    }

    private static MemberName logicalName(Declaration declaration) {
        return isGetter(declaration)
                ? PropertyNames.fromGetter(declaration.member().name())
                : declaration.member().name();
    }

    private static boolean isGetter(Declaration declaration) {
        return declaration.member().kind() == ElementKind.METHOD;
    }

    private static TypeName qualifiedName(TypeHeader host, MemberName member, SourceLocation memberOrigin) {
        TypeName container = container(host);
        try {
            return container.member(SymbolNames.typeName(SymbolNames.hostName(hostName(host)), member));
        } catch (IllegalArgumentException invalid) {
            throw new CodegenException(DiagnosticCode.SG603,
                Subject.Member.MEMBER.describe(member, host.canonicalName()) + ": "
                    + invalid.getMessage(), memberOrigin);
        }
    }

    /** The canonical name of the references container of {@code host}, a top-level type of its package. */
    private static TypeName container(TypeHeader host) {
        try {
            return host.scope().packageName().type(SymbolNames.containerName(hostName(host)));
        } catch (IllegalArgumentException invalid) {
            throw new CodegenException(DiagnosticCode.SG603, Subject.Type.HOST.describe(host.canonicalName()) + ": "
                + invalid.getMessage(), origin(host));
        }
    }

    /** The canonical name of {@code host} without its package, which for a nested host is still dotted. */
    private static SpelledName hostName(TypeHeader host) {
        return host.canonicalName().within(host.scope().packageName());
    }

    private static Signature signature(DeclarationIndex index, TypeHeader declaring, TypeHeader.Member member) {
        List<RenderedType> parameterTypes = new ArrayList<>();
        for (TypeUse parameter : member.parameterTypes()) {
            parameterTypes.add(index.canonicalize(declaring, parameter).render());
        }
        return new Signature(declaring.canonicalName(), member.kind(), member.name(), parameterTypes);
    }

    /**
     * The anchor of a host. Only original sources are hosts, so this is the fallback for a declaration read
     * from a binary, which has no source position of its own.
     */
    private static SourceLocation origin(TypeHeader host) {
        return host.origin().orElseThrow(() -> new IllegalStateException(
                host.describeNotOriginal(Subject.Type.HOST)));
    }

    private static CodegenException sharedContainer(TypeName container, TypeHeader first, TypeHeader second) {
        return new CodegenException(DiagnosticCode.SG603, Subject.Type.REFERENCES_CONTAINER.describe(container)
                + " is generated for both " + first.canonicalName() + " at " + Origins.describe(origin(first)) + " and "
                + second.canonicalName() + " at " + Origins.describe(origin(second)), origin(first));
    }

    private static CodegenException duplicateProperty(TypeHeader host, MemberName logicalName, Declaration first,
            Declaration second) {
        return new CodegenException(DiagnosticCode.SG603,
                Subject.Member.PROPERTY.describe(logicalName, host.canonicalName())
                + " is declared twice, by " + describe(first) + " and by " + describe(second),
                second.member().origin().orElseGet(() -> origin(host)));
    }

    /** Names one declaration by kind, so two declarations that spell the same name stay distinguishable. */
    private static String describe(Declaration declaration) {
        return (isGetter(declaration) ? Subject.Member.METHOD : Subject.Member.FIELD)
                .describe(declaration.member().name());
    }

    private static CodegenException sharedSymbol(TypeHeader host, MemberName member) {
        return new CodegenException(DiagnosticCode.SG603, Subject.Member.SYMBOL.describe(member, host.canonicalName())
                + " is exported as both a method and a property", origin(host));
    }

    private static Map<TypeName, SymbolKind> roles() {
        Map<TypeName, SymbolKind> roles = new LinkedHashMap<>();
        roles.put(TypeName.of(GraphAction.class), SymbolKind.ACTION);
        roles.put(TypeName.of(GraphGuard.class), SymbolKind.GUARD);
        roles.put(TypeName.of(GraphHook.class), SymbolKind.HOOK);
        roles.put(TypeName.of(GraphCondition.class), SymbolKind.CONDITION);
        roles.put(TypeName.of(GraphProperty.class), SymbolKind.PROPERTY);
        roles.put(TypeName.of(GraphLookup.class), SymbolKind.LOOKUP);
        return Collections.unmodifiableMap(roles);
    }

    /**
     * One marked declaration a host exports: the header that declares it, the member itself, the role that
     * declaration spells and whether the exporting host is the one that declares it.
     */
    private record Declaration(TypeHeader declaring, TypeHeader.Member member, SymbolKind role,
            boolean local) {
    }

    /**
     * Identifies a declaration by the type that declares it, so an override is never merged into its base, and
     * by its kind, so a field never equals a same-named method that declares no parameter.
     */
    private record Signature(TypeName declaring, ElementKind kind, MemberName name, List<RenderedType> parameterTypes) {
    }
}
