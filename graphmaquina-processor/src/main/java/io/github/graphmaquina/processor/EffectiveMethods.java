package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.GraphAction;
import io.github.graphmaquina.annotation.GraphCondition;
import io.github.graphmaquina.annotation.GraphGuard;
import io.github.graphmaquina.annotation.GraphHook;
import io.github.graphmaquina.annotation.GraphLookup;
import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.processor.model.Binding;
import java.lang.annotation.Annotation;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeMirror;

/**
 * The methods a host really has, as javac sees them: one entry per declaration that is still reachable after
 * overriding and carries a role, each with that role and with the signature it has in that host.
 *
 * <p>A role is part of the contract a marker declares, so an override that spells no marker of its own keeps
 * the role of the declaration it overrides; {@link javax.lang.model.util.Elements#overrides} decides that, not
 * a name and an arity. Two overloads of one name never lend each other a role. The signature is the one
 * {@code Types.asMemberOf} gives in the host, so a contract inherited from a generic base is read with the
 * host's own arguments substituted for the base's type variables.</p>
 *
 * <p>The methods of a host are listed once per round, however many references name it: {@link #of} keeps what it
 * answered for each host, and {@link #forget}, which the processor calls at the start of every round, drops it with
 * the members javac enters afresh in that round. So are the supertypes of a host, which {@link #overridden} walks for
 * each of its methods: they are walked once per round, and forgotten with the rest.</p>
 */
final class EffectiveMethods {

    private static final Map<Class<? extends Annotation>, SymbolKind> ROLES = roles();

    private final Signatures signatures;
    private final Annotations annotations;
    private final Map<TypeElement, Effective> listed = new HashMap<>();
    private final Map<TypeElement, List<TypeElement>> walked = new HashMap<>();

    /** What {@link #of} answered for a host, with the very type it was asked for. */
    private record Effective(DeclaredType host, List<Binding> methods) { }

    EffectiveMethods(Signatures signatures) {
        this.signatures = signatures;
        this.annotations = new Annotations(signatures.elements());
    }

    /** The role one declaration spells, together with the marker that spells it, for anchoring a diagnostic. */
    record Marker(SymbolKind role, AnnotationMirror mirror) { }

    /**
     * Every method of {@code host} that carries a role, its own or the one it inherits from the contract it
     * overrides, with the signature it has in this host. Methods without a role are left out: they are not
     * exported, so nothing may bind to them.
     */
    List<Binding> of(DeclaredType host) {
        TypeElement element = (TypeElement) host.asElement();
        Effective known = listed.get(element);
        if (known != null && signatures.same(known.host(), host)) {
            return known.methods();
        }
        List<Binding> methods = list(host, element);
        listed.put(element, new Effective(host, methods));
        return methods;
    }

    /** Drops what {@link #of} answered and the supertypes walked, with the members of the round they were read in. */
    void forget() {
        listed.clear();
        walked.clear();
    }

    private List<Binding> list(DeclaredType host, TypeElement element) {
        List<Binding> effective = new ArrayList<>();
        for (Element member : signatures.elements().getAllMembers(element)) {
            if (member.getKind() != ElementKind.METHOD) {
                continue;
            }
            ExecutableElement method = (ExecutableElement) member;
            Optional<SymbolKind> role = role(method, element);
            if (role.isEmpty()) {
                continue;
            }
            ExecutableType effectiveType = signatures.asMemberOf(host, method);
            effective.add(new Binding(element, method, effectiveType, role.get(), List.of(),
                    method.getModifiers().contains(Modifier.STATIC),
                    async(role.get(), effectiveType.getReturnType())));
        }
        return List.copyOf(effective);
    }

    /** The role {@code method} declares itself, or empty when it declares none. */
    Optional<Marker> marker(ExecutableElement method) {
        for (Map.Entry<Class<? extends Annotation>, SymbolKind> role : ROLES.entrySet()) {
            Optional<AnnotationMirror> mirror = annotations.find(method, role.getKey());
            if (mirror.isPresent()) {
                return Optional.of(new Marker(role.getValue(), mirror.get()));
            }
        }
        return Optional.empty();
    }

    /** The marked declarations {@code method} overrides, seen from {@code host}, nearest supertype first. */
    List<ExecutableElement> overridden(ExecutableElement method, TypeElement host) {
        List<ExecutableElement> contracts = new ArrayList<>();
        for (TypeElement supertype : supertypes(host)) {
            for (Element member : signatures.members().declared(supertype, method.getSimpleName())) {
                if (member.getKind() != ElementKind.METHOD) {
                    continue;
                }
                ExecutableElement contract = (ExecutableElement) member;
                if (marker(contract).isPresent()
                        && signatures.elements().overrides(method, contract, host)) {
                    contracts.add(contract);
                }
            }
        }
        return contracts;
    }

    /** The role of {@code method} in {@code host}: the one it declares, or the one its contract declares. */
    private Optional<SymbolKind> role(ExecutableElement method, TypeElement host) {
        Optional<Marker> own = marker(method);
        if (own.isPresent()) {
            return Optional.of(own.get().role());
        }
        List<ExecutableElement> contracts = overridden(method, host);
        return contracts.isEmpty() ? Optional.empty() : marker(contracts.get(0)).map(Marker::role);
    }

    /** Only an action or a guard may answer later, and only when its result is a completion stage. */
    private boolean async(SymbolKind role, TypeMirror returned) {
        if (role != SymbolKind.ACTION && role != SymbolKind.GUARD) {
            return false;
        }
        return signatures.erasureIs(returned, CompletionStage.class)
                || signatures.subtype(returned, CompletionStage.class);
    }

    /** Every supertype of {@code host}, transitively, each one once, walked once per round. */
    private List<TypeElement> supertypes(TypeElement host) {
        return walked.computeIfAbsent(host, (TypeElement key) -> walk(key));
    }

    /**
     * Every supertype of {@code host}, transitively, each one once, in the order of a walk breadth first, each type's
     * direct supertypes in the order javac gives them.
     */
    private List<TypeElement> walk(TypeElement host) {
        List<TypeElement> found = new ArrayList<>();
        Set<TypeElement> visited = new LinkedHashSet<>();
        Deque<TypeMirror> pending = new ArrayDeque<>(signatures.types().directSupertypes(host.asType()));
        while (!pending.isEmpty()) {
            TypeMirror current = pending.removeFirst();
            if (!(current instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement element)) {
                continue;
            }
            if (!visited.add(element)) {
                continue;
            }
            found.add(element);
            pending.addAll(signatures.types().directSupertypes(current));
        }
        return List.copyOf(found);
    }

    private static Map<Class<? extends Annotation>, SymbolKind> roles() {
        Map<Class<? extends Annotation>, SymbolKind> roles = new LinkedHashMap<>();
        roles.put(GraphAction.class, SymbolKind.ACTION);
        roles.put(GraphGuard.class, SymbolKind.GUARD);
        roles.put(GraphHook.class, SymbolKind.HOOK);
        roles.put(GraphCondition.class, SymbolKind.CONDITION);
        roles.put(GraphLookup.class, SymbolKind.LOOKUP);
        return Collections.unmodifiableMap(roles);
    }
}
