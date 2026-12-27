package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.GraphProperty;
import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.model.PropertyDescriptor;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.Property;
import io.github.graphmaquina.processor.model.StateAccess;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/**
 * Turns a property symbol into the accessors one use needs.
 *
 * <p>A marker on a getter exports that reader and no other: the declaration it names is resolved on the type
 * that declares it and then read as a member of the entity, so an accessor inherited from a generic base is
 * seen with the entity's own arguments. A marker on a field exports the property its name spells, and its readers
 * are searched by the conventions, as {@code p()}, {@code getP()}, {@code isP()}. Writers are searched by the
 * conventions whichever marker exported the property, as {@code setP(x)} before {@code p(x)}. Within one writer
 * alternative the most specific parameter wins; two that no rule orders are reported rather than decided by the
 * order the members are found in.</p>
 */
final class PropertyResolver {

    private final Map<TypeName, SymbolDescriptor> symbols;
    private final MissingExportIndex missingIndex;
    private final Signatures signatures;
    private final Accessors accessors;
    private final Diagnostics diagnostics;
    private final Annotations annotations;

    PropertyResolver(Map<TypeName, SymbolDescriptor> symbols, MissingExportIndex missingIndex, Signatures signatures,
            Accessors accessors, Diagnostics diagnostics) {
        this.symbols = symbols;
        this.missingIndex = missingIndex;
        this.signatures = signatures;
        this.accessors = accessors;
        this.diagnostics = diagnostics;
        this.annotations = new Annotations(signatures.elements());
    }

    /** The identity reader of {@code machine}: a public instance method taking nothing and returning a value. */
    Optional<Property> id(TypeMirror symbol, MachineTypes machine, DiagnosticAnchor anchor) {
        return declaration(symbol, machine, anchor)
                .flatMap((PropertyDescriptor property) -> read(property, machine, returned -> true, "a value", anchor));
    }

    /** The state reader and writer of {@code machine}: the reader returns its states, the writer accepts them. */
    Optional<StateAccess> state(TypeMirror symbol, MachineTypes machine, DiagnosticAnchor anchor) {
        Optional<PropertyDescriptor> declaration = declaration(symbol, machine, anchor);
        if (declaration.isEmpty()) {
            return Optional.empty();
        }
        Optional<Property> reader = read(declaration.get(), machine,
                (TypeMirror returned) -> signatures.same(returned, machine.states()), machine.statesName().value(),
                anchor);
        Optional<Property> writer = write(declaration.get(), machine, machine.states(), anchor);
        return reader.isEmpty() || writer.isEmpty()
                ? Optional.empty()
                : Optional.of(new StateAccess(reader.get(), writer.get()));
    }

    /**
     * The reader of {@code machine} that returns the peers a watch of {@code peer} follows: a
     * {@code Collection<? extends P>} or a subtype of it, never a raw collection, which only an unchecked conversion
     * would turn into one.
     */
    Optional<Property> peers(TypeMirror symbol, MachineTypes machine, MachineTypes peer, DiagnosticAnchor anchor) {
        TypeMirror collection = signatures.declared(Collection.class, signatures.extendsWildcard(peer.entity()));
        return declaration(symbol, machine, anchor).flatMap((PropertyDescriptor property) -> read(property, machine,
                (TypeMirror returned) -> signatures.subtypeOf(returned, collection),
                "Collection<? extends " + peer.entityName() + ">", anchor));
    }

    /** The reader of the peer entity that returns the owner a watch reevaluates, directly or as an Optional. */
    Optional<Property> owner(TypeMirror symbol, MachineTypes machine, MachineTypes peer, DiagnosticAnchor anchor) {
        return declaration(symbol, peer, anchor).flatMap((PropertyDescriptor property) -> read(property, peer,
                (TypeMirror returned) -> signatures.same(returned,
                        signatures.declared(Optional.class, machine.entity()))
                        || signatures.assignable(returned, machine.entity()),
                "Optional<" + machine.entityName() + "> or " + machine.entityName(), anchor));
    }

    /** The reader of {@code parent} that returns the entity of its sub-machine {@code child} as an Optional. */
    Optional<Property> child(TypeMirror symbol, MachineTypes parent, MachineTypes child, DiagnosticAnchor anchor) {
        TypeMirror expected = signatures.declared(Optional.class, child.entity());
        return declaration(symbol, parent, anchor).flatMap((PropertyDescriptor property) -> read(property, parent,
                (TypeMirror returned) -> signatures.same(returned, expected), "Optional<" + child.entityName() + ">",
                anchor));
    }

    /** The reader of the sub-machine {@code child} that returns the entity of its {@code parent} as an Optional. */
    Optional<Property> parent(TypeMirror symbol, MachineTypes parent, MachineTypes child, DiagnosticAnchor anchor) {
        TypeMirror expected = signatures.declared(Optional.class, parent.entity());
        return declaration(symbol, child, anchor).flatMap((PropertyDescriptor property) -> read(property, child,
                (TypeMirror returned) -> signatures.same(returned, expected), "Optional<" + parent.entityName() + ">",
                anchor));
    }

    /**
     * The property {@code symbol} names on the entity of {@code host}, or empty after reporting {@code SG605}
     * when it is not a property symbol of this compilation or names another entity, and {@code SG602} when it comes
     * from a dependency whose export index is missing or does not list it.
     */
    private Optional<PropertyDescriptor> declaration(TypeMirror symbol, MachineTypes host, DiagnosticAnchor anchor) {
        Optional<SymbolResolver.Reference> reference = SymbolResolver.reference(symbol, SymbolKind.PROPERTY,
                anchor, symbols, missingIndex, annotations, diagnostics);
        if (reference.isEmpty()) {
            return Optional.empty();
        }
        SymbolDescriptor descriptor = reference.get().descriptor();
        if (!signatures.same(reference.get().host(), host.entity())) {
            anchor.report(diagnostics, DiagnosticCode.SG605, descriptor.qualifiedName() + " is a property of "
                    + descriptor.host() + ", not of " + host.entityName());
            return Optional.empty();
        }
        if (descriptor.property().isEmpty()) {
            anchor.report(diagnostics, DiagnosticCode.SG605,
                    descriptor.qualifiedName() + " names no property declaration");
        }
        return descriptor.property();
    }

    /**
     * The reader of {@code property} whose returned type {@code accepts}, or empty after reporting
     * {@code SG503}. A marked getter is the only reader tried; a marked field is read by the conventions.
     */
    private Optional<Property> read(PropertyDescriptor property, MachineTypes host, Predicate<TypeMirror> accepts,
            String expectedDescription, DiagnosticAnchor anchor) {
        for (Property candidate : readers(property, host.entity())) {
            TypeMirror returned = candidate.accessor().effectiveType().getReturnType();
            if (returned.getKind() != TypeKind.VOID && accepts.test(returned)) {
                return Optional.of(candidate);
            }
        }
        anchor.report(diagnostics, DiagnosticCode.SG503, host.entityName() + " has no public reader for property '"
                + property.logicalName() + "' returning " + expectedDescription + describe(property));
        return Optional.empty();
    }

    /** The readers to try, in order: the marked getter alone, or the conventional names of a marked field. */
    private List<Property> readers(PropertyDescriptor property, DeclaredType entity) {
        List<Property> candidates = new ArrayList<>();
        if (property.directGetter()) {
            marked(property, entity).ifPresent((ExecutableElement method) ->
                    candidates.add(accessors.property(entity, method)));
            return candidates;
        }
        for (MemberName name : Accessors.readerNames(property.logicalName())) {
            for (ExecutableElement method : accessors.methods(entity, name, 0)) {
                candidates.add(accessors.property(entity, method));
            }
        }
        return candidates;
    }

    /**
     * The writer of {@code property} that accepts {@code value}: the {@code setP} alternative before the
     * {@code p} one, and within an alternative the most specific parameter. Empty after reporting
     * {@code SG503} when none accepts it, or when two of one alternative are not ordered by specificity.
     */
    private Optional<Property> write(PropertyDescriptor property, MachineTypes host, TypeMirror value,
            DiagnosticAnchor anchor) {
        for (MemberName name : Accessors.writerNames(property.logicalName())) {
            List<Property> fitting = new ArrayList<>();
            for (ExecutableElement method : accessors.methods(host.entity(), name, 1)) {
                Property candidate = accessors.property(host.entity(), method);
                if (signatures.assignable(value, parameter(candidate))) {
                    fitting.add(candidate);
                }
            }
            if (fitting.isEmpty()) {
                continue;
            }
            Optional<Property> selected = mostSpecific(fitting);
            if (selected.isEmpty()) {
                anchor.report(diagnostics, DiagnosticCode.SG503,
                        host.entityName() + "." + name + " is ambiguous for property '"
                        + property.logicalName() + "': " + parameters(fitting) + " all accept " + value
                        + " and none is more specific than the others");
            }
            return selected;
        }
        anchor.report(diagnostics, DiagnosticCode.SG503, host.entityName() + " has no public writer for property '"
                + property.logicalName() + "': expected " + Accessors.writerNames(property.logicalName()).get(0)
                + '(' + value + ") or " + property.logicalName() + '(' + value + ')');
        return Optional.empty();
    }

    /** The one writer whose parameter every other writer's parameter is a supertype of, when there is one. */
    private Optional<Property> mostSpecific(List<Property> writers) {
        for (Property candidate : writers) {
            boolean specific = true;
            for (Property other : writers) {
                specific &= signatures.assignable(parameter(candidate), parameter(other));
            }
            if (specific) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * The declaration a marked getter names, read as the member of {@code entity} that answers a call to it.
     * A getter the generated code could not call — one that is not public, or that is static and so is not
     * called on an entity at all — is no reader: the marker names it, so no other one stands in for it.
     * Neither is one of a type the entity no longer extends or implements, which the entity has no such member of.
     * The type that declares the getter is taken among the entity and its supertypes, as
     * {@link CanonicalNames#declaring} takes it.
     */
    private Optional<ExecutableElement> marked(PropertyDescriptor property, DeclaredType entity) {
        Predicate<Element> getter = (Element member) -> member.getKind() == ElementKind.METHOD
                && member.getSimpleName().contentEquals(property.declarationName().value())
                && ((ExecutableElement) member).getParameters().isEmpty();
        Optional<TypeElement> declaring = Optional.ofNullable(CanonicalNames.declaring(signatures.members(),
                (TypeElement) entity.asElement(), property.declaringType(), property.declarationName(),
                getter.and((Element member) -> annotations.find(member, GraphProperty.class).isPresent())));
        if (declaring.isEmpty()) {
            return Optional.empty();
        }
        for (Element member : signatures.members().declared(declaring.get(), property.declarationName())) {
            if (getter.test(member)) {
                ExecutableElement method = (ExecutableElement) member;
                return Accessors.isPublicInstance(method)
                        ? effective(method, entity)
                        : Optional.empty();
            }
        }
        return Optional.empty();
    }

    /**
     * The member of {@code entity} a call to {@code declaration} runs: itself, or the override that hides it. Empty
     * when {@code entity} has neither, since the type that declares {@code declaration} is no supertype of it.
     */
    private Optional<ExecutableElement> effective(ExecutableElement declaration, DeclaredType entity) {
        TypeElement element = (TypeElement) entity.asElement();
        for (Element member : signatures.members().all(element, declaration.getSimpleName())) {
            if (member.getKind() != ElementKind.METHOD) {
                continue;
            }
            ExecutableElement method = (ExecutableElement) member;
            if (method.equals(declaration) || signatures.elements().overrides(method, declaration, element)) {
                return Optional.of(method);
            }
        }
        return Optional.empty();
    }

    private static TypeMirror parameter(Property writer) {
        return writer.accessor().effectiveType().getParameterTypes().get(0);
    }

    private static String parameters(List<Property> writers) {
        List<String> types = new ArrayList<>();
        for (Property writer : writers) {
            types.add(parameter(writer).toString());
        }
        return String.join(" and ", types);
    }

    /** Names the declaration the marker chose, so a reader that was not searched for is not looked for twice. */
    private static String describe(PropertyDescriptor property) {
        return property.directGetter()
                ? ": the marker names " + property.declaringType() + '.' + property.declarationName() + "()"
                : "";
    }
}
