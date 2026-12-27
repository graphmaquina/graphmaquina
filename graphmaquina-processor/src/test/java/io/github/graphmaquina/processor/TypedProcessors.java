package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.gen.BoundInvocation;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.Property;
import io.github.graphmaquina.processor.model.StateAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * The processor {@link TypedBindingsTest} and {@link TypedPropertiesTest} run instead of the real one,
 * {@link Resolving}: it asks the typed resolvers for the symbols a test named, over the very elements javac gives
 * it, and records what came back. It is a public static class of this public top-level class because javac
 * instantiates a processor reflectively from the name given to {@code -processor}.
 */
public final class TypedProcessors {

    private TypedProcessors() { }

    /** The three types the resolvers need of a machine: its entity, its states and its transition identifiers. */
    record MachineNames(TypeName entity, TypeName states, TypeName transitions) { }

    /** The machine over {@code fx.Doc}, which almost every request is for. */
    static final MachineNames DOCS = new MachineNames(FxTypes.DOC, FxTypes.DOC_STATUS, FxTypes.DOC_TRANSITION);

    /** The machine over {@code fx.Page}, the peer of the other one. */
    static final MachineNames PAGES = new MachineNames(FxTypes.PAGE, FxTypes.PAGE_STATUS, FxTypes.PAGE_TRANSITION);

    /** Which of the four property uses a request exercises; each one has its own requirements. */
    public enum Use { ID, STATE, PEERS, OWNER }

    /**
     * Resolves what the test asked for in the first round. The facade of a request is the entity of its machine, which
     * {@link SymbolResolver} reads for the package the companion would be generated in, and every fixture lives in
     * package {@code fx}.
     */
    public static final class Resolving extends AbstractProcessor {

        private static final VariableName ENTITY = new VariableName("entity");

        private static final List<Ask> ASKS = new ArrayList<>();
        private static final Map<Asked, String> RESOLVED = new LinkedHashMap<>();
        private static final Map<Asked, String> CALLS = new LinkedHashMap<>();

        private ManifestRegistry registry = ManifestRegistry.unloaded();
        private boolean answered;

        /** What an answer is kept under: the symbol, and the role or the property use it was resolved for. */
        private record Asked(TypeName symbol, Enum<?> use) { }

        /** One resolution a test asks for: the symbol, what it is used as, and the machines that use it. */
        private record Ask(Asked asked, Optional<Bindings.Role> role, Optional<Use> property, MachineNames machine,
                Optional<MachineNames> peer) { }

        /** Forgets the requests and the answers of a previous compilation. */
        static void reset() {
            ASKS.clear();
            RESOLVED.clear();
            CALLS.clear();
        }

        /** Asks for the method {@code symbol} names when it is used as {@code role} by {@code machine}. */
        static void method(TypeName symbol, Bindings.Role role, MachineNames machine) {
            ASKS.add(new Ask(new Asked(symbol, role), Optional.of(role), Optional.empty(), machine,
                    Optional.empty()));
        }

        /** The same, for a role whose signature also mentions {@code peer}. */
        static void method(TypeName symbol, Bindings.Role role, MachineNames machine, MachineNames peer) {
            ASKS.add(new Ask(new Asked(symbol, role), Optional.of(role), Optional.empty(), machine,
                    Optional.of(peer)));
        }

        /** Asks for the accessors {@code symbol} names when {@code machine} uses it as {@code use}. */
        static void property(TypeName symbol, Use use, MachineNames machine) {
            ASKS.add(new Ask(new Asked(symbol, use), Optional.empty(), Optional.of(use), machine,
                    Optional.empty()));
        }

        /** The same, for a use that reads or returns the entity of {@code peer}. */
        static void property(TypeName symbol, Use use, MachineNames machine, MachineNames peer) {
            ASKS.add(new Ask(new Asked(symbol, use), Optional.empty(), Optional.of(use), machine,
                    Optional.of(peer)));
        }

        /** What the resolver answered for a method request, or empty when it reported a diagnostic instead. */
        static Optional<String> resolved(TypeName symbol, Bindings.Role role) {
            return Optional.ofNullable(RESOLVED.get(new Asked(symbol, role)));
        }

        /** The call the emitter writes for a method request, on a receiver named {@code host}. */
        static Optional<String> emitted(TypeName symbol, Bindings.Role role) {
            return Optional.ofNullable(CALLS.get(new Asked(symbol, role)));
        }

        /** What the resolver answered for a property request, or empty when it reported a diagnostic. */
        static Optional<String> resolved(TypeName symbol, Use use) {
            return Optional.ofNullable(RESOLVED.get(new Asked(symbol, use)));
        }

        @Override
        public synchronized void init(ProcessingEnvironment environment) {
            super.init(environment);
            registry = ManifestRegistry.load(environment);
        }

        @Override
        public Set<String> getSupportedOptions() {
            return Set.of(ProcessorOption.ANNOTATION_MANIFEST.toString());
        }

        @Override
        public Set<String> getSupportedAnnotationTypes() {
            return registry.supportedAnnotationTypes().stream().map(TypeName::value)
                    .collect(Collectors.toUnmodifiableSet());
        }

        @Override
        public SourceVersion getSupportedSourceVersion() {
            return SourceVersion.latestSupported();
        }

        @Override
        public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
            if (answered || round.processingOver() || registry.manifest().isEmpty()) {
                return true;
            }
            answered = true;
            Elements elements = processingEnv.getElementUtils();
            Types types = processingEnv.getTypeUtils();
            Signatures signatures = new Signatures(elements, types);
            Diagnostics diagnostics = new Diagnostics(processingEnv);
            Map<TypeName, SymbolDescriptor> symbols = SymbolResolver.symbols(registry.manifest().orElseThrow());
            MissingExportIndex missingIndex = new MissingExportIndex(elements, processingEnv.getFiler());
            BoundInvocation invocations = new BoundInvocation(elements, types);
            SymbolResolver methods = new SymbolResolver(symbols, missingIndex, signatures,
                    new EffectiveMethods(signatures), new Bindings(signatures), invocations, diagnostics);
            PropertyResolver properties = new PropertyResolver(symbols, missingIndex, signatures,
                    new Accessors(signatures), diagnostics);
            for (Ask ask : ASKS) {
                answer(ask, methods, properties, invocations, elements);
            }
            return true;
        }

        private void answer(Ask ask, SymbolResolver methods, PropertyResolver properties,
                BoundInvocation invocations, Elements elements) {
            TypeElement element = elements.getTypeElement(ask.asked().symbol().value());
            if (element == null) {
                throw new IllegalStateException("the fixture does not declare " + ask.asked().symbol());
            }
            TypeMirror symbol = element.asType();
            DiagnosticAnchor anchor = DiagnosticAnchor.of(element);
            MachineTypes machine = machine(ask.machine(), elements);
            Optional<MachineTypes> peer = ask.peer().map(name -> machine(name, elements));
            if (ask.role().isPresent()) {
                methods.resolve(symbol, ask.role().get(), machine, peer, anchor).ifPresent((Binding binding) -> {
                    record(ask, describe(binding));
                    CALLS.put(ask.asked(),
                            invocations.callExpression(binding, "host", lambdaParameters(binding)));
                });
                return;
            }
            answerProperty(ask, properties, symbol, machine, peer, anchor);
        }

        private static void answerProperty(Ask ask, PropertyResolver properties, TypeMirror symbol,
                MachineTypes machine, Optional<MachineTypes> peer, DiagnosticAnchor anchor) {
            switch (ask.property().orElseThrow()) {
                case ID -> properties.id(symbol, machine, anchor)
                        .ifPresent(property -> record(ask, describe(property)));
                case STATE -> properties.state(symbol, machine, anchor)
                        .ifPresent(access -> record(ask, describe(access)));
                case PEERS -> properties.peers(symbol, machine, peer.orElseThrow(), anchor)
                        .ifPresent(property -> record(ask, describe(property)));
                case OWNER -> properties.owner(symbol, machine, peer.orElseThrow(), anchor)
                        .ifPresent(property -> record(ask, describe(property)));
            }
        }

        private static void record(Ask ask, String answer) {
            RESOLVED.put(ask.asked(), answer);
        }

        /** The machine over the types {@code names} names. */
        private MachineTypes machine(MachineNames names, Elements elements) {
            TypeElement entity = elements.getTypeElement(names.entity().value());
            TypeElement states = elements.getTypeElement(names.states().value());
            TypeElement transitions = elements.getTypeElement(names.transitions().value());
            return new MachineTypes(entity, (DeclaredType) entity.asType(), entity,
                    (DeclaredType) states.asType(), states, constants(states, StateName::new),
                    (DeclaredType) transitions.asType(), transitions, constants(transitions, TransitionName::new));
        }

        /** The constants of an enum, each named by {@code name}, in the order it declares them. */
        private static <N> List<N> constants(TypeElement type, Function<String, N> name) {
            List<N> constants = new ArrayList<>();
            for (Element member : type.getEnclosedElements()) {
                if (member.getKind() == ElementKind.ENUM_CONSTANT) {
                    constants.add(name.apply(member.getSimpleName().toString()));
                }
            }
            return constants;
        }

        /** The names the generated lambda gives its parameters, one per argument the call passes. */
        private static List<VariableName> lambdaParameters(Binding binding) {
            return switch (binding.arguments().size()) {
                case 3 -> List.of(ENTITY, new VariableName("peers"), new VariableName("view"));
                case 2 -> List.of(ENTITY, new VariableName("commit"));
                default -> List.of(binding.role() == SymbolKind.HOOK ? ENTITY : new VariableName("context"));
            };
        }

        /**
         * The host that owns the call, the declaration it selected and the signature that declaration has here,
         * then {@code static} and {@code async} for a binding that is either.
         */
        private static String describe(Binding binding) {
            TypeElement declaring = (TypeElement) binding.method().getEnclosingElement();
            StringJoiner parameters = new StringJoiner(", ", "(", ")");
            for (TypeMirror parameter : binding.effectiveType().getParameterTypes()) {
                parameters.add(parameter.toString());
            }
            return binding.owner().getQualifiedName() + "#" + declaring.getQualifiedName() + '.'
                    + binding.methodName() + parameters + (binding.isStatic() ? " static" : "")
                    + (binding.async() ? " async" : "");
        }

        /** The accessor a property selected and what it reads or writes here. */
        private static String describe(Property property) {
            StringJoiner parameters = new StringJoiner(", ", "(", ")");
            for (TypeMirror parameter : property.accessor().effectiveType().getParameterTypes()) {
                parameters.add(parameter.toString());
            }
            return property.method().value() + parameters + ": " + property.accessor().effectiveType().getReturnType();
        }

        private static String describe(StateAccess access) {
            return describe(access.reader()) + " / " + describe(access.writer());
        }
    }
}
