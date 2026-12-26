package io.github.graphmaquina.codegen.manifest;

import com.google.gson.JsonObject;
import com.google.gson.stream.JsonWriter;
import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.manifest.JsonMember.Candidate;
import io.github.graphmaquina.codegen.manifest.JsonMember.Graph;
import io.github.graphmaquina.codegen.manifest.JsonMember.Model;
import io.github.graphmaquina.codegen.manifest.JsonMember.Origin;
import io.github.graphmaquina.codegen.manifest.JsonMember.Property;
import io.github.graphmaquina.codegen.manifest.JsonMember.Symbol;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.PropertyDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Converts {@link GenerationModel} and its parts to and from the JSON shape documented on {@link ManifestCodec}.
 * Identity lists are sorted before writing: graphs by facade, symbols by qualified name, a graph's peers, a
 * symbol's kinds by name and its candidates by name, then by their parameter types. A graph's declared states,
 * its declared transition identifiers and a member's parameter types keep their original, semantically ordered
 * sequence.
 *
 * <p>Package-private: {@link ManifestCodec} is the only public JSON boundary of this package.
 */
final class GenerationModelJson {

    private GenerationModelJson() {
    }

    static void write(JsonWriter writer, GenerationModel model) throws IOException {
        writer.beginObject();
        JsonSupport.name(writer, Model.GRAPHS);
        writer.beginArray();
        for (GraphDescriptor graph : model.graphs().stream()
                .sorted(Comparator.comparing(GraphDescriptor::facade)).toList()) {
            writeGraph(writer, graph);
        }
        writer.endArray();
        JsonSupport.name(writer, Model.SYMBOLS);
        writer.beginArray();
        for (SymbolDescriptor symbol : model.symbols().stream()
                .sorted(Comparator.comparing(SymbolDescriptor::qualifiedName)).toList()) {
            writeSymbol(writer, symbol);
        }
        writer.endArray();
        writer.endObject();
    }

    static GenerationModel read(JsonObject object, Path file) {
        List<GraphDescriptor> graphs = JsonSupport.requireArray(object, Model.GRAPHS, file).asList().stream()
            .map(element -> readGraph(JsonSupport.asObject(element, file), file)).toList();
        List<SymbolDescriptor> symbols = JsonSupport.requireArray(object, Model.SYMBOLS, file).asList().stream()
            .map(element -> readSymbol(JsonSupport.asObject(element, file), file)).toList();
        return new GenerationModel(graphs, symbols);
    }

    private static void writeOrigin(JsonWriter writer, SourceLocation origin) throws IOException {
        writer.beginObject();
        JsonSupport.name(writer, Origin.PATH).value(origin.path().value());
        JsonSupport.name(writer, Origin.LINE).value(origin.line());
        JsonSupport.name(writer, Origin.COLUMN).value(origin.column());
        writer.endObject();
    }

    private static SourceLocation readOrigin(JsonObject object, Path file) {
        SourcePath path = JsonSupport.requireString(object, Origin.PATH, SourcePath::new, file);
        long line = JsonSupport.requireLong(object, Origin.LINE, file);
        long column = JsonSupport.requireLong(object, Origin.COLUMN, file);
        return new SourceLocation(path, line, column);
    }

    private static void writeGraph(JsonWriter writer, GraphDescriptor graph) throws IOException {
        writer.beginObject();
        JsonSupport.name(writer, Graph.FACADE).value(graph.facade().value());
        JsonSupport.name(writer, Graph.PACKAGE_NAME).value(graph.packageName().value());
        JsonSupport.name(writer, Graph.ENTITY_TYPE).value(graph.entityType().value());
        JsonSupport.name(writer, Graph.STATE_TYPE).value(graph.stateType().value());
        JsonSupport.name(writer, Graph.STATES);
        JsonSupport.writeStringArray(writer, graph.states(), StateName::value);
        JsonSupport.name(writer, Graph.TRANSITION_TYPE).value(graph.transitionType().value());
        JsonSupport.name(writer, Graph.TRANSITIONS);
        JsonSupport.writeStringArray(writer, graph.transitions(), TransitionName::value);
        JsonSupport.name(writer, Graph.PEERS);
        JsonSupport.writeStringArray(writer, JsonSupport.sortedCopy(graph.peers()), TypeName::value);
        JsonSupport.name(writer, Graph.ORIGIN);
        writeOrigin(writer, graph.origin());
        writer.endObject();
    }

    private static GraphDescriptor readGraph(JsonObject object, Path file) {
        TypeName facade = JsonSupport.requireString(object, Graph.FACADE, TypeName::new, file);
        PackageName packageName = JsonSupport.requireString(object, Graph.PACKAGE_NAME, PackageName::new, file);
        RenderedType entityType = JsonSupport.requireString(object, Graph.ENTITY_TYPE, RenderedType::new, file);
        TypeName stateType = JsonSupport.requireString(object, Graph.STATE_TYPE, TypeName::new, file);
        List<StateName> states = JsonSupport.requireStringArray(object, Graph.STATES, StateName::new, file);
        TypeName transitionType = JsonSupport.requireString(object, Graph.TRANSITION_TYPE, TypeName::new, file);
        List<TransitionName> transitions = JsonSupport.requireStringArray(object, Graph.TRANSITIONS,
            TransitionName::new, file);
        List<TypeName> peers = JsonSupport.requireStringArray(object, Graph.PEERS, TypeName::new, file);
        SourceLocation origin = readOrigin(JsonSupport.requireObject(object, Graph.ORIGIN, file), file);
        return new GraphDescriptor(facade, packageName, entityType, stateType, states, transitionType,
            transitions, peers, origin);
    }

    private static void writeMember(JsonWriter writer, MemberDescriptor member) throws IOException {
        writer.beginObject();
        JsonSupport.name(writer, Candidate.DECLARING_TYPE).value(member.declaringType().value());
        JsonSupport.name(writer, Candidate.NAME).value(member.name().value());
        JsonSupport.name(writer, Candidate.PARAMETER_TYPES);
        JsonSupport.writeStringArray(writer, member.parameterTypes(), RenderedType::value);
        JsonSupport.name(writer, Candidate.RETURN_TYPE).value(member.returnType().value());
        JsonSupport.name(writer, Candidate.ROLE).value(member.role().name());
        JsonSupport.name(writer, Candidate.STATIC_MEMBER).value(member.staticMember());
        JsonSupport.name(writer, Candidate.ORIGIN);
        writeOrigin(writer, member.origin());
        writer.endObject();
    }

    private static MemberDescriptor readMember(JsonObject object, Path file) {
        TypeName declaringType = JsonSupport.requireString(object, Candidate.DECLARING_TYPE, TypeName::new, file);
        MemberName name = JsonSupport.requireString(object, Candidate.NAME, MemberName::new, file);
        List<RenderedType> parameterTypes = JsonSupport.requireStringArray(object, Candidate.PARAMETER_TYPES,
            RenderedType::new, file);
        RenderedType returnType = JsonSupport.requireString(object, Candidate.RETURN_TYPE, RenderedType::new, file);
        SymbolKind role = JsonSupport.requireString(object, Candidate.ROLE,
            (String spelling) -> parseSymbolKind(spelling, file), file);
        boolean staticMember = JsonSupport.requireBoolean(object, Candidate.STATIC_MEMBER, file);
        SourceLocation origin = readOrigin(JsonSupport.requireObject(object, Candidate.ORIGIN, file), file);
        return new MemberDescriptor(declaringType, name, parameterTypes, returnType, role, staticMember, origin);
    }

    private static void writeProperty(JsonWriter writer, PropertyDescriptor property) throws IOException {
        writer.beginObject();
        JsonSupport.name(writer, Property.DECLARING_TYPE).value(property.declaringType().value());
        JsonSupport.name(writer, Property.LOGICAL_NAME).value(property.logicalName().value());
        JsonSupport.name(writer, Property.DECLARATION_NAME).value(property.declarationName().value());
        JsonSupport.name(writer, Property.DIRECT_GETTER).value(property.directGetter());
        JsonSupport.name(writer, Property.ORIGIN);
        writeOrigin(writer, property.origin());
        writer.endObject();
    }

    private static PropertyDescriptor readProperty(JsonObject object, Path file) {
        TypeName declaringType = JsonSupport.requireString(object, Property.DECLARING_TYPE, TypeName::new, file);
        MemberName logicalName = JsonSupport.requireString(object, Property.LOGICAL_NAME, MemberName::new, file);
        MemberName declarationName = JsonSupport.requireString(object, Property.DECLARATION_NAME,
            MemberName::new, file);
        boolean directGetter = JsonSupport.requireBoolean(object, Property.DIRECT_GETTER, file);
        SourceLocation origin = readOrigin(JsonSupport.requireObject(object, Property.ORIGIN, file), file);
        return new PropertyDescriptor(declaringType, logicalName, declarationName, directGetter, origin);
    }

    private static void writeSymbol(JsonWriter writer, SymbolDescriptor symbol) throws IOException {
        writer.beginObject();
        JsonSupport.name(writer, Symbol.QUALIFIED_NAME).value(symbol.qualifiedName().value());
        JsonSupport.name(writer, Symbol.HOST).value(symbol.host().value());
        JsonSupport.name(writer, Symbol.MEMBER).value(symbol.member().value());
        JsonSupport.name(writer, Symbol.KINDS);
        writer.beginArray();
        for (SymbolKind kind : sortedKinds(symbol.kinds())) {
            writer.value(kind.name());
        }
        writer.endArray();
        JsonSupport.name(writer, Symbol.CANDIDATES);
        writer.beginArray();
        for (MemberDescriptor candidate : symbol.candidates().stream()
                .sorted(Comparator.comparing(MemberDescriptor::name)
                    .thenComparing(member -> member.parameterTypes().stream()
                        .map(RenderedType::value).collect(Collectors.joining(","))))
                .toList()) {
            writeMember(writer, candidate);
        }
        writer.endArray();
        if (symbol.property().isPresent()) {
            JsonSupport.name(writer, Symbol.PROPERTY);
            writeProperty(writer, symbol.property().get());
        }
        JsonSupport.name(writer, Symbol.ORIGIN);
        writeOrigin(writer, symbol.origin());
        writer.endObject();
    }

    private static SymbolDescriptor readSymbol(JsonObject object, Path file) {
        TypeName qualifiedName = JsonSupport.requireString(object, Symbol.QUALIFIED_NAME, TypeName::new, file);
        TypeName host = JsonSupport.requireString(object, Symbol.HOST, TypeName::new, file);
        MemberName member = JsonSupport.requireString(object, Symbol.MEMBER, MemberName::new, file);
        Set<SymbolKind> kinds = EnumSet.noneOf(SymbolKind.class);
        kinds.addAll(JsonSupport.requireStringArray(object, Symbol.KINDS,
            (String spelling) -> parseSymbolKind(spelling, file), file));
        List<MemberDescriptor> candidates = JsonSupport.requireArray(object, Symbol.CANDIDATES, file).asList().stream()
            .map(element -> readMember(JsonSupport.asObject(element, file), file)).toList();
        JsonObject propertyObject = JsonSupport.optionalObject(object, Symbol.PROPERTY, file);
        Optional<PropertyDescriptor> property = propertyObject == null
            ? Optional.empty()
            : Optional.of(readProperty(propertyObject, file));
        SourceLocation origin = readOrigin(JsonSupport.requireObject(object, Symbol.ORIGIN, file), file);
        return new SymbolDescriptor(qualifiedName, host, member, kinds, candidates, property, origin);
    }

    private static SymbolKind parseSymbolKind(String spelling, Path file) {
        try {
            return SymbolKind.valueOf(spelling);
        } catch (IllegalArgumentException cause) {
            throw new CodegenException(DiagnosticCode.SG602, "unknown symbol kind '" + spelling + "' in " + file);
        }
    }

    private static List<SymbolKind> sortedKinds(Set<SymbolKind> kinds) {
        return kinds.stream().sorted(Comparator.comparing(SymbolKind::name)).toList();
    }
}
