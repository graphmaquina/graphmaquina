package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.GeneratedSymbol;
import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.PublishedEntries;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MachineParameter;
import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.PropertyDescriptor;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.ElementNames;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Matches one manifest against the declarations javac actually has.
 *
 * <p>The manifest was written by a separate tool, from the sources as they were before this compilation
 * started. Every name it carries is therefore a claim, not a fact: a generated annotation must exist and must
 * carry the metadata that says which machine it belongs to, a machine's states must still be the constants of
 * its enum, and a symbol must still name a member that exists. A claim that no longer holds means the
 * generation is stale, and the whole manifest is refused rather than used in part. An enum a claim names that this
 * compilation does not declare, while the class file of its machine still passes it to {@code Machine}, is reported as
 * missing from the classpath rather than as a stale claim, and the whole manifest is refused all the same.</p>
 *
 * <p>Existence, identity and the declared signature are checked here. Whether a member's effective signature suits the
 * role it declares is the frontend's work, once the model is being built.</p>
 *
 * <p>Every type a claim names is looked up by its canonical name as {@link CanonicalNames} looks one up: for the
 * package of the declaration the claim was read from, the facade's for its enums and its vocabulary and the host's for
 * its symbol types and the host itself, and among the host and its supertypes for the types that declare its members.
 * The package of a vocabulary annotation or a symbol type, which is that of its facade or its host, is its name without
 * the last two segments.</p>
 */
final class ManifestChecks {

    private ManifestChecks() { }

    /** What a manifest claims of a type it names, which starts the reason not to trust the claim. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Claim {
        ANNOTATION_TYPE(Verb.LISTS, ProcessorSubject.ANNOTATION_TYPE::describe),
        VOCABULARY(Verb.LISTS, TypeName::value),
        MACHINE(Verb.DESCRIBES, Subject.Type.MACHINE::describe),
        SYMBOL(Verb.DESCRIBES, (TypeName type) -> Subject.Member.SYMBOL.describe() + " " + type),
        SYMBOL_DETAIL(Verb.DESCRIBES, TypeName::value);

        private final Verb verb;
        private final Function<TypeName, String> subjectDescription;

        String describe(TypeName type) {
            return verb + " " + subjectDescription.apply(type);
        }
    }

    /** What a manifest does with a type it names, printed as the claim says it. */
    private enum Verb {
        LISTS, DESCRIBES;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The first reason {@code manifest} cannot be trusted, phrased to follow the manifest's own path in a
     * diagnostic, or empty when every claim it makes holds. {@code types} walks the supertypes of a facade.
     */
    static Optional<String> distrustReason(CompileManifest manifest, Elements elements, Types types) {
        Optional<String> versions = versions(manifest);
        if (versions.isPresent()) {
            return versions;
        }
        Optional<String> duplicates = duplicates(manifest);
        if (duplicates.isPresent()) {
            return duplicates;
        }
        Annotations annotations = new Annotations(elements);
        MemberIndex members = new MemberIndex(elements);
        for (ExportIndex index : manifest.indexes()) {
            Optional<String> problem = index(index, members, annotations, types);
            if (problem.isPresent()) {
                return problem;
            }
        }
        return Optional.empty();
    }

    /** The manifest and every index it carries must be written by this exact tool, for this exact schema. */
    private static Optional<String> versions(CompileManifest manifest) {
        ToolVersion tool = ToolVersion.current();
        if (manifest.schemaVersion() != GenerationFiles.SCHEMA_VERSION) {
            return Optional.of(describeSchema("declares", manifest.schemaVersion()));
        }
        if (!manifest.toolVersion().equals(tool)) {
            return Optional.of(describeTool("was", manifest.toolVersion(), tool));
        }
        for (ExportIndex index : manifest.indexes()) {
            String statement = "carries the index of " + index.compilationId();
            if (index.schemaVersion() != GenerationFiles.SCHEMA_VERSION) {
                return Optional.of(describeSchema(statement + " at", index.schemaVersion()));
            }
            if (!index.toolVersion().equals(tool)) {
                return Optional.of(describeTool(statement + ",", index.toolVersion(), tool));
            }
        }
        return Optional.empty();
    }

    /** Ends {@code statement}, about a file of the schema {@code version}, which this processor does not read. */
    private static String describeSchema(String statement, int version) {
        return statement + " schema version " + version + ", but this processor reads version "
                + GenerationFiles.SCHEMA_VERSION;
    }

    /** Ends {@code statement}, about a file that {@code writer} wrote, which is not {@code tool}, this one. */
    private static String describeTool(String statement, ToolVersion writer, ToolVersion tool) {
        return statement + " written by StateGraph " + writer + ", but this processor is StateGraph " + tool;
    }

    /** One name may be claimed once. Two indexes claiming it would make the owner of a declaration ambiguous. */
    private static Optional<String> duplicates(CompileManifest manifest) {
        Set<TypeName> annotationTypes = new HashSet<>();
        Set<TypeName> facades = new HashSet<>();
        Set<TypeName> symbols = new HashSet<>();
        for (ExportIndex index : manifest.indexes()) {
            for (TypeName type : index.annotationTypes()) {
                if (!annotationTypes.add(type)) {
                    return Optional.of(describeRepeated(Claim.ANNOTATION_TYPE, type));
                }
            }
            for (GraphDescriptor graph : index.model().graphs()) {
                if (!facades.add(graph.facade())) {
                    return Optional.of(describeRepeated(Claim.MACHINE, graph.facade()));
                }
            }
            for (SymbolDescriptor symbol : index.model().symbols()) {
                if (!symbols.add(symbol.qualifiedName())) {
                    return Optional.of(describeRepeated(Claim.SYMBOL, symbol.qualifiedName()));
                }
            }
        }
        return Optional.empty();
    }

    private static String describeRepeated(Claim claim, TypeName type) {
        return claim.describe(type) + " twice";
    }

    private static Optional<String> index(ExportIndex index, MemberIndex members, Annotations annotations,
            Types types) {
        Map<TypeName, GraphDescriptor> graphs = new LinkedHashMap<>();
        for (GraphDescriptor graph : index.model().graphs()) {
            graphs.put(graph.facade(), graph);
            Optional<String> problem = enums(graph, members, types);
            if (problem.isPresent()) {
                return problem;
            }
        }
        for (TypeName type : index.annotationTypes()) {
            Optional<String> problem = vocabulary(type, graphs, members, annotations);
            if (problem.isPresent()) {
                return problem;
            }
        }
        for (SymbolDescriptor symbol : index.model().symbols()) {
            Optional<String> problem = symbol(symbol, members, annotations, types);
            if (problem.isPresent()) {
                return problem;
            }
        }
        return Optional.empty();
    }

    /**
     * A machine's states and its transition identifiers are the constants of its two enums, in the order those
     * enums declare them.
     */
    private static Optional<String> enums(GraphDescriptor graph, MemberIndex members, Types types) {
        Optional<String> states = constants(graph, MachineParameter.STATE, graph.stateType(), graph.states(),
                StateName::new, members, types);
        if (states.isPresent()) {
            return states;
        }
        return constants(graph, MachineParameter.TRANSITION, graph.transitionType(), graph.transitions(),
                TransitionName::new, members, types);
    }

    /**
     * One enum of {@code graph}, which its facade passes to {@code Machine} for {@code parameter}: it must still be
     * declared, still be an enum, and still declare {@code claimed}, each made what {@code fromText} makes of
     * its text. An enum this compilation does not declare that the facade, as javac reads it, still passes to
     * {@code Machine}, a type javac cannot resolve spelled as the index names it, is missing from this compilation's
     * classpath, which says nothing of the index: that type may live in another artifact the classpath leaves out, or
     * the producer's artifact may have lost it.
     */
    private static <N> Optional<String> constants(GraphDescriptor graph, MachineParameter parameter, TypeName type,
            List<N> claimed, Function<String, N> fromText, MemberIndex members, Types types) {
        String claim = Claim.MACHINE.describe(graph.facade()) + " over the " + parameter + " enum " + type;
        Optional<TypeElement> found = Optional.ofNullable(CanonicalNames.type(members, type, graph.packageName()));
        if (found.isEmpty() && passesUnresolved(graph, parameter, type, members, types)) {
            return Optional.of(claim
                + ", which that machine passes to Machine but this compilation's classpath does not declare"
                + PublishedEntries.MISSING_TYPE_REMEDY);
        }
        Optional<TypeElement> declaration =
                found.filter((TypeElement element) -> element.getKind() == ElementKind.ENUM);
        if (declaration.isEmpty()) {
            return Optional.of(Refusals.describeUndeclared(claim));
        }
        List<N> declared = new ArrayList<>();
        for (Element member : declaration.get().getEnclosedElements()) {
            if (member.getKind() == ElementKind.ENUM_CONSTANT) {
                declared.add(fromText.apply(member.getSimpleName().toString()));
            }
        }
        if (!declared.equals(claimed)) {
            return Optional.of(PublishedEntries.staleConstantsDescription(type, parameter, claimed, declared));
        }
        return Optional.empty();
    }

    /**
     * Whether the facade of {@code graph}, as javac reads it, passes {@code Machine} for {@code parameter} a type javac
     * cannot resolve whose name is {@code type}.
     */
    private static boolean passesUnresolved(GraphDescriptor graph, MachineParameter parameter, TypeName type,
            MemberIndex members, Types types) {
        return Optional.ofNullable(CanonicalNames.type(members, graph.facade(), graph.packageName()))
                .flatMap((TypeElement facade) -> StructuralChecks.findMachine(types, facade.asType()))
                .filter((DeclaredType machine) -> machine.getTypeArguments().size() > parameter.position())
                .map((DeclaredType machine) -> machine.getTypeArguments().get(parameter.position()))
                .filter((TypeMirror argument) -> argument.getKind() == TypeKind.ERROR && name(argument).equals(type))
                .isPresent();
    }

    /** A listed annotation type must exist, be an annotation, and say which machine of this index it serves. */
    private static Optional<String> vocabulary(TypeName type, Map<TypeName, GraphDescriptor> graphs,
            MemberIndex members, Annotations annotations) {
        Optional<TypeElement> element = Optional
                .ofNullable(CanonicalNames.type(members, type, CanonicalNames.packageOfMemberType(type)))
                .filter((TypeElement found) -> found.getKind() == ElementKind.ANNOTATION_TYPE);
        if (element.isEmpty()) {
            return Optional.of(Refusals.describeUndeclared(Claim.ANNOTATION_TYPE.describe(type)) + " as an annotation");
        }
        String claim = Claim.VOCABULARY.describe(type);
        Optional<Annotations.Values<AnnotationElement.GeneratedVocabulary>> metadata =
                annotations.vocabulary(element.get());
        if (metadata.isEmpty()) {
            return Optional.of(claim + " as generated vocabulary, but that type carries no"
                + " @GeneratedVocabulary metadata");
        }
        Optional<TypeName> machine = typeName(metadata.get().value(
                AnnotationElement.GeneratedVocabulary.MACHINE));
        if (machine.isEmpty()) {
            return Optional.of(claim + ", whose machine this compilation does not declare");
        }
        Optional<GraphDescriptor> graph = Optional.ofNullable(graphs.get(machine.get()));
        if (graph.isEmpty()) {
            return Optional.of(claim + ", whose machine " + machine.get() + " it does not describe");
        }
        for (AnnotationValue peer : metadata.get().array(
                AnnotationElement.GeneratedVocabulary.PEER)) {
            Optional<TypeName> name = typeName(peer);
            if (name.isEmpty()) {
                return Optional.of(claim + ", whose peer this compilation does not declare");
            }
            if (!graph.get().peers().contains(name.get())) {
                return Optional.of(claim + ", whose peer " + name.get() + " is not a peer of " + machine.get());
            }
        }
        return Optional.empty();
    }

    /**
     * The name of the type a class literal of generated metadata names, and empty when this compilation does not
     * declare that type, as after its source was deleted: javac then gives the value as no type at all.
     */
    private static Optional<TypeName> typeName(AnnotationValue value) {
        return value.getValue() instanceof TypeMirror type ? Optional.of(name(type)) : Optional.empty();
    }

    /** A symbol must exist, name the host and member the manifest gives it, and still resolve to a member. */
    private static Optional<String> symbol(SymbolDescriptor symbol, MemberIndex members, Annotations annotations,
            Types types) {
        PackageName hostPackage = CanonicalNames.packageOfMemberType(symbol.qualifiedName());
        Optional<TypeElement> element =
                Optional.ofNullable(CanonicalNames.type(members, symbol.qualifiedName(), hostPackage));
        if (element.isEmpty()) {
            return Optional.of(Refusals.describeUndeclared(Claim.SYMBOL.describe(symbol.qualifiedName())));
        }
        String claim = Claim.SYMBOL_DETAIL.describe(symbol.qualifiedName());
        Optional<Annotations.Values<AnnotationElement.GeneratedSymbol>> metadata = annotations.symbol(element.get());
        if (metadata.isEmpty()) {
            return Optional.of(claim + " as a generated symbol, but that type"
                + " carries no @GeneratedSymbol metadata");
        }
        Optional<TypeName> host = typeName(metadata.get().value(AnnotationElement.GeneratedSymbol.HOST));
        Optional<TypeElement> hostType =
                Optional.ofNullable(CanonicalNames.type(members, symbol.host(), hostPackage));
        if (host.isPresent() && !host.get().equals(symbol.host())) {
            return Optional.of(describeNamed(claim + describeHost(symbol), host.get()));
        }
        MemberName member = new MemberName(
                (String) metadata.get().value(AnnotationElement.GeneratedSymbol.MEMBER).getValue());
        if (!member.equals(symbol.member())) {
            return Optional.of(describeNamed(claim + " as " + Subject.Member.MEMBER.describe(symbol.member()), member));
        }
        // By name: the type may have been generated against a version of the library with a role this one lacks.
        Set<MemberName> declared = new LinkedHashSet<>();
        for (AnnotationValue kind : metadata.get().array(AnnotationElement.GeneratedSymbol.KINDS)) {
            declared.add(TypedValues.constantName(kind));
        }
        Set<MemberName> described = new LinkedHashSet<>();
        for (SymbolKind kind : symbol.kinds()) {
            described.add(new MemberName(kind.name()));
        }
        if (!declared.equals(described)) {
            return Optional.of("gives " + symbol.qualifiedName() + " the roles " + described
                + ", but that type declares " + declared);
        }
        if (host.isEmpty() || hostType.isEmpty()) {
            return Optional.of(Refusals.describeUndeclared(
                Claim.SYMBOL.describe(symbol.qualifiedName()) + describeHost(symbol)));
        }
        return originals(symbol, hostType.get(), members, new AwaitedTypes(members, types));
    }

    private static String describeHost(SymbolDescriptor symbol) {
        return " on " + Subject.Type.HOST.describe(symbol.host());
    }

    /** Ends {@code statement}, about what a generated type names, with {@code named}, what it names instead. */
    private static <N> String describeNamed(String statement, N named) {
        return statement + ", but that type names " + named;
    }

    /**
     * The original declarations must still have the signatures the generator recorded; {@code host} is the host of
     * {@code symbol}. One that {@code awaited} says javac may only list in a later round is not refused here:
     * {@link ExportValidator} checks in that round whether its host still declares it.
     */
    private static Optional<String> originals(SymbolDescriptor symbol, TypeElement host, MemberIndex members,
            AwaitedTypes awaited) {
        String claim = Claim.SYMBOL_DETAIL.describe(symbol.qualifiedName()) + " over ";
        for (MemberDescriptor candidate : symbol.candidates()) {
            if (!declares(members, host, candidate.declaringType(), candidate.name(),
                    (Element member) -> matches(member, candidate))
                    && !awaited.hide(host, candidate)) {
                return Optional.of(Refusals.describeLostMember(claim + OwnedMember.of(candidate)
                    + candidate.parameterTypes() + " returning " + candidate.returnType())
                    + " with the same signature");
            }
        }
        Optional<PropertyDescriptor> property = symbol.property();
        if (property.isPresent() && !declares(members, host, property.get().declaringType(),
                property.get().declarationName(), (Element member) ->
                member.getSimpleName().contentEquals(property.get().declarationName().value()))) {
            return Optional.of(Refusals.describeLostMember(claim + OwnedMember.of(property.get())));
        }
        return Optional.empty();
    }

    /** Compare declaration types, before substituting host arguments or selecting a role's effective overload. */
    private static boolean matches(Element member, MemberDescriptor candidate) {
        if (!member.getSimpleName().contentEquals(candidate.name().value())
                || member.getModifiers().contains(Modifier.STATIC) != candidate.staticMember()) {
            return false;
        }
        if (member instanceof ExecutableElement method) {
            return ManifestTypes.parameters(method).equals(candidate.parameterTypes())
                    && ManifestTypes.render(method.getReturnType()).equals(candidate.returnType());
        }
        return member.getKind() == ElementKind.FIELD && candidate.parameterTypes().isEmpty()
                && ManifestTypes.render(member.asType()).equals(candidate.returnType());
    }

    /**
     * Whether the type {@code declaringType} names declares a member named {@code name} that {@code wanted} accepts,
     * that type looked up as the declaring type of such a member of {@code host}.
     */
    private static boolean declares(MemberIndex members, TypeElement host, TypeName declaringType, MemberName name,
            Predicate<Element> wanted) {
        TypeElement type = CanonicalNames.declaring(members, host, declaringType, name, wanted);
        return type != null && members.declared(type, name).stream().anyMatch(wanted);
    }

    /** The canonical name of a type an annotation value or a type argument names. */
    private static TypeName name(TypeMirror type) {
        if (type instanceof DeclaredType declared && declared.asElement() instanceof TypeElement element) {
            return ElementNames.type(element);
        }
        return new TypeName(type.toString());
    }
}
