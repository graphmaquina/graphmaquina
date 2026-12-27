package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.GenerateGraphApi;
import io.github.graphmaquina.annotation.StateGraphs;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.processor.gen.BoundInvocation;
import io.github.graphmaquina.processor.gen.Emitted;
import io.github.graphmaquina.processor.gen.MachineGenerator;
import io.github.graphmaquina.processor.gen.SetGenerator;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.SetModel;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.util.ElementFilter;

/**
 * Entry point. Claims the annotations {@link ManifestRegistry} enumerates for this compilation, the fixed ones
 * and the generated ones alike, so it coexists with other processors and never matches a name it does not own.
 *
 * <p>Because exact annotation-value positions need javac's public {@code Trees} API, which Gradle's wrapped processing
 * environment cannot expose, this processor does not register for Gradle incremental annotation processing. Where no
 * {@code Trees} is available to the processor, because the environment is not plain javac or the processor's class
 * loader cannot load {@code com.sun.source}, the diagnostics keep Messager's anchors. Build adapters may still skip
 * unchanged compilation tasks through their normal up-to-date checks.</p>
 *
 * <p>What the processor learns is kept for the whole compilation, not for one round: a machine is resolved
 * once, its companion is handed to the {@code Filer} once, and a machine that failed is not built again by the
 * set that holds it. Each declaration is handled in the round it appears in, unless it waits for a later round as
 * the last paragraph says, and the round that ends the compilation publishes what the compilation verified, unless
 * this processor reported an error or javac says the round before raised one.</p>
 *
 * <p>Every round reports the generated vocabulary written where no builder reads it, and the machine that
 * vocabulary belongs to is not generated, nor is a machine whose vocabulary sits on the facade of another machine,
 * which that facade's builder refuses. An export that does not hold stops the generation and the publication
 * of the whole compilation, but not its validation: every other declaration is still checked, and only a machine
 * that uses such an export is left out without a word of its own. A generated name an existing type already
 * takes is a collision, unless that type is this processor's own output of a previous compilation that the build
 * did not retire, which is reported as such. Two companion names that differ only in case are a collision too where
 * the volume of the companions' sources or of the class output does not tell names apart; and a facade or a set
 * whose companion would write a name that a type or a field of the companion's scope takes is refused, as
 * {@link CompanionScope} decides, before its companion is written. A refused declaration withholds only what depends
 * on it: its own companion and, for a machine, the companion of a set that holds it. The round goes on, and every
 * declaration of it is still checked. A type that a later round brings into the package of a companion already
 * written, and that takes a name the companion writes, is reported at that companion's facade or set.</p>
 *
 * <p>Only a machine some round hands to this processor gets a companion. javac hands none of the sources it
 * compiles implicitly, from the source path, so a set that holds such a machine of this compilation is reported
 * and gets no companion either, and an index that names one is not published.</p>
 *
 * <p>A value javac could not resolve yet, a class literal or a constant that gives a text or a number, may name a type
 * a later round brings: one another processor generates, or a companion this one writes. javac hands such a value to
 * the processor unread, resolves it in the round that brings that type, and reports it once processing is over only if
 * no round did. The values of an annotation this processor does not claim, the application's or another tool's, are
 * never read, so they never hold a machine back, even where they name its own companion. A machine some round handed
 * whose own declarations, on the facade or on one of its members, hold such a value waits instead, by name, for the
 * first round that resolves it, and is built and generated in that round; so does a set that holds it. A value the
 * round that ends processing still finds unresolved is javac's alone to refuse: that machine is then built like a
 * machine whose vocabulary is misplaced, every other problem of its declarations is reported, but nothing is concluded
 * from its graph as a whole, which misses what that value declares, and neither it nor a set that holds it gets a
 * companion; nor is the index, which names it, published.</p>
 *
 * <p>A machine waits in the same way while a method of its facade takes a type javac could not resolve yet, whose
 * qualified name the companion writes. So does every machine, with the check of the exports, while the entity of a
 * machine or a host of this compilation extends such a type, an overload of an exported method or of the writer of a
 * property takes one, or what an exported member answers is or extends one, as {@link AwaitedTypes} tells: until a
 * round brings that type, javac knows neither what the entity is nor the members the host has. When none does, javac
 * refuses that type and this processor says nothing of the machines, whose problems could be that type's.</p>
 *
 * <p>A companion written in the last round would come too late for the imports, the fields and the signatures that name
 * it, so while a machine waits for a type this processor asks javac for one more round, as {@link GeneratedSources}
 * does. When no processor brought a type to that round, the companions of the machines that wait are written ahead, as
 * the declarations stand. Nothing else of them is kept or reported: they wait still, in case that type comes later, and
 * a companion that would then be another one is reported.</p>
 */
public final class StateGraphProcessor extends AbstractProcessor {

    private ManifestRegistry manifests = ManifestRegistry.unloaded();
    private boolean reportedManifest;
    private boolean validatedExports;
    private boolean awaiting;
    private boolean idle;
    private Set<TypeName> invalidExports = Set.of();
    private Diagnostics diagnostics;
    private ExportValidator exports;
    private ExportIndexWriter indexes;
    private BoundInvocation invocations;
    private Signatures signatures;
    private EffectiveMethods effective;
    private Optional<TypedMachineModelBuilder> typed = Optional.empty();
    private Optional<VocabularyPlacement> placement = Optional.empty();
    private RuntimeNameCheck runtimeNames;
    private CompanionScope scope;
    private MissingExportIndex missingIndex;
    private GeneratedSources sources;
    private SetModelBuilder sets;
    private Map<TypeName, MachineModel> models;
    private Set<TypeName> failed;
    private Set<TypeName> withheld;
    private Set<TypeName> handed;
    private Set<TypeName> deferred;
    private Set<TypeName> deferredSets;
    private Map<TypeName, Emitted> generated;
    private Set<TypeName> verified;

    @Override
    public Set<String> getSupportedOptions() {
        return Stream.of(ProcessorOption.values()).map(ProcessorOption::toString)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return manifests.supportedAnnotationTypes().stream().map(TypeName::value)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public synchronized void init(ProcessingEnvironment env) {
        super.init(env);
        manifests = ManifestRegistry.load(env);
        diagnostics = new Diagnostics(env);
        models = new LinkedHashMap<>();
        failed = new HashSet<>();
        withheld = new HashSet<>();
        handed = new HashSet<>();
        deferred = new LinkedHashSet<>();
        deferredSets = new LinkedHashSet<>();
        generated = new LinkedHashMap<>();
        verified = new LinkedHashSet<>();
        signatures = new Signatures(env.getElementUtils(), env.getTypeUtils());
        Annotations annotations = new Annotations(env.getElementUtils());
        effective = new EffectiveMethods(signatures);
        exports = new ExportValidator(signatures, effective, diagnostics);
        indexes = new ExportIndexWriter(env);
        invocations = new BoundInvocation(env.getElementUtils(), env.getTypeUtils());
        sets = new SetModelBuilder(annotations, signatures, diagnostics, invocations);
        runtimeNames = new RuntimeNameCheck(env, manifests.manifest(), diagnostics);
        scope = new CompanionScope(env.getElementUtils(), diagnostics, runtimeNames.companions());
        missingIndex = new MissingExportIndex(env.getElementUtils(), env.getFiler());
        sources = new GeneratedSources(env.getFiler());
        placement = manifests.manifest().map((CompileManifest manifest) ->
                new VocabularyPlacement(manifest, annotations, diagnostics));
        typed = manifests.manifest().map((CompileManifest manifest) -> TypedPipeline.modelBuilder(manifest,
                env.getElementUtils(), annotations, signatures, effective, invocations, missingIndex, diagnostics));
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotationTypes, RoundEnvironment round) {
        forgetMembers();
        idle = sources.idle(round);
        reportManifestFailure();
        scope.checkLaterTypes();
        placement.ifPresent((VocabularyPlacement check) -> withheld.addAll(check.report(annotationTypes, round)));
        validateExports(round);
        // Each scan visits every element of the round, so the facades and the sets are listed once for both readers.
        Set<? extends Element> facades = round.getElementsAnnotatedWith(GenerateGraphApi.class);
        Set<? extends Element> setDeclarations = round.getElementsAnnotatedWith(StateGraphs.class);
        runtimeNames.validate(round, facades, setDeclarations, scope);
        for (TypeElement type : waited(deferred)) {
            resolve(type, round);
        }
        for (Element element : facades) {
            handed.add(ElementNames.type((TypeElement) element));
            resolve((TypeElement) element, round);
        }
        List<TypeElement> declaredSets = waited(deferredSets);
        declaredSets.addAll(ElementFilter.typesIn(setDeclarations));
        for (TypeElement type : declaredSets) {
            if (awaiting && !round.processingOver() || holdsDeferred(type)) {
                deferredSets.add(ElementNames.type(type));
                if (idle) {
                    diagnostics.quietly(() -> generate(type, round));
                }
                continue;
            }
            generate(type, round);
        }
        if (!idle && !round.processingOver() && (awaiting || awaitsInput())) {
            sources.askForRound();
        }
        publish(round);
        return true;
    }

    /** Builds the set {@code type} and writes its companion, unless either is refused. */
    private void generate(TypeElement type, RoundEnvironment round) {
        Optional<SetModel> set = sets.build(type, (TypeElement machine) -> held(machine, type, round));
        Optional<Emitted> companion = set
                .filter((SetModel model) -> !runtimeNames.refused(ElementNames.type(type)))
                .map((SetModel model) -> SetGenerator.emit(model, invocations));
        if (companion.isPresent() && scope.admits(type, SetGenerator.qualifiedName(set.get()).simpleName(),
                SetGenerator.MEMBER_TYPES, Set.of(), companion.get().written()) && invalidExports.isEmpty()) {
            write(SetGenerator.qualifiedName(set.get()), companion.get(), type);
        }
    }

    /** Whether a machine waits for the type of an input, not only for a value of its annotations. */
    private boolean awaitsInput() {
        return deferred.stream().map(TypeName::value).map(processingEnv.getElementUtils()::getTypeElement)
                .anyMatch(AwaitedTypes::taken);
    }

    /**
     * The declarations {@code names} kept waiting for a later round, looked up again by name, since javac enters
     * every source again in each round and only the elements of that round see the types it brought. {@code names}
     * is emptied: a declaration that must wait still is put back in it.
     */
    private List<TypeElement> waited(Set<TypeName> names) {
        List<TypeElement> types = new ArrayList<>();
        for (TypeName name : names) {
            types.add(processingEnv.getElementUtils().getTypeElement(name.value()));
        }
        names.clear();
        return types;
    }

    /**
     * Whether a method the set {@code type} declares returns a machine that waits for a later round, so that the
     * set, whose companion could not build that machine yet, waits with it.
     */
    private boolean holdsDeferred(TypeElement type) {
        for (ExecutableElement method : ElementFilter.methodsIn(type.getEnclosedElements())) {
            if (method.getReturnType() instanceof DeclaredType returned
                    && returned.asElement() instanceof TypeElement machine
                    && deferred.contains(ElementNames.type(machine))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Drops every listing of members an earlier round made, which the members javac enters afresh in this round
     * replace: the members each type declares and inherits, the effective methods of each host and its supertypes,
     * and the methods of each owner a generated call competes with. Within a round each of them is listed once,
     * however many declarations name it.
     */
    private void forgetMembers() {
        signatures.members().forget();
        effective.forget();
        invocations.forget();
    }

    /** A manifest the registry refused is reported once: init has no round to anchor a diagnostic at. */
    private void reportManifestFailure() {
        if (reportedManifest) {
            return;
        }
        reportedManifest = true;
        manifests.failureReason().ifPresent((String reason) -> diagnostics.error(DiagnosticCode.SG602, reason));
    }

    /**
     * Checks once, against javac's own declarations, whether the members this compilation exports hold, and
     * records every local export as verified once they all hold; a single failure verifies none of them.
     *
     * <p>An export that does not hold stops what the compilation generates and publishes, and nothing else: every
     * declaration is still validated, so the build reports all its problems at once. Only a machine that uses such
     * an export is left out, without a word, since a graph built on it would only repeat at every use what the
     * export's own {@code SG604} already reported.</p>
     *
     * <p>While a type no round has brought keeps javac from telling what the exports are checked for, they wait, and
     * every machine and set waits with them. In the round that ends processing, javac is about to refuse that type:
     * the exports are never checked, and nothing more is reported.</p>
     */
    private void validateExports(RoundEnvironment round) {
        if (validatedExports) {
            return;
        }
        AwaitedTypes types = new AwaitedTypes(signatures.members(), processingEnv.getTypeUtils());
        awaiting = manifests.manifest()
                .filter((CompileManifest manifest) -> types.hold(manifest.local().model())).isPresent();
        if (awaiting) {
            if (round.processingOver()) {
                diagnostics.mute();
            }
            return;
        }
        validatedExports = true;
        manifests.manifest().ifPresent((CompileManifest manifest) -> {
            invalidExports = exports.validate(manifest);
            if (invalidExports.isEmpty()) {
                manifest.local().model().symbols().stream().map(SymbolDescriptor::qualifiedName).forEach(verified::add);
            }
        });
    }

    /**
     * The model of {@code machine}, which the set {@code set} holds. A machine the index of this compilation names, or
     * that javac read from a source no index lists, that no round handed to this processor, which is what javac does
     * with a source it compiles implicitly, from the source path, has no companion, and the set's companion could not
     * build it without one: that is reported as {@code SG602} at the set, whose companion is not generated either. So
     * is a machine that no index lists and that comes from a dependency whose export index is missing or does not list
     * it: its vocabulary is read only where an index lists it.
     */
    private Optional<MachineModel> held(TypeElement machine, TypeElement set, RoundEnvironment round) {
        TypeName name = ElementNames.type(machine);
        if (!handed.contains(name) && (manifests.isLocal(name)
                || !manifests.isListed(name) && AwaitedTypes.fromSource(processingEnv.getElementUtils(), machine))) {
            diagnostics.error(DiagnosticCode.SG602,
                    set.getQualifiedName() + " holds " + name + ", which this compilation never"
                    + " processed, so neither gets a companion: javac does not process a source it compiles"
                    + " implicitly, from the source path, so pass every source of the compilation to javac", set);
            return Optional.empty();
        }
        Optional<String> unlisted = manifests.isListed(name) ? Optional.empty() : missingIndex.unlistedReason(machine);
        if (unlisted.isPresent()) {
            diagnostics.error(DiagnosticCode.SG602,
                    set.getQualifiedName() + " holds " + name + ", but " + name + unlisted.get(),
                    set);
            return Optional.empty();
        }
        return resolve(machine, round);
    }

    /**
     * A machine's model, built once for the whole compilation. Only a machine some round handed to the processor gets
     * its companion generated, and only such a machine counts as verified for the index; one that is not, a machine
     * from the classpath, which carries its companion in its own jar already, is built on demand for the set that holds
     * it. A handed machine whose declarations hold a value javac has not resolved is not built yet: it waits for a
     * later round, which may bring the type that value names, and is built in the first round that resolves it. So does
     * one whose facade takes a type javac has not resolved. One that the round ending processing still finds
     * unresolved, like a machine from the classpath whose declarations hold such a value, is built as a machine whose
     * vocabulary is misplaced is: javac refuses that value or that type. While the exports wait, so does every handed
     * machine. The companion of a machine that waits for a type is written ahead in a round to which no processor
     * brought one. A machine whose vocabulary is written where no builder reads it, or on the facade of another
     * machine, is still built, so every other problem of its declarations is reported, but without the checks of its
     * graph as a whole, which misses that vocabulary, and it is never generated. Nor is a machine whose companion name
     * was refused, which is still built and checked like every other machine of the round.
     */
    private Optional<MachineModel> resolve(TypeElement type, RoundEnvironment round) {
        TypeName name = ElementNames.type(type);
        if (models.containsKey(name)) {
            return Optional.of(models.get(name));
        }
        if (failed.contains(name) || AnnotationValueScan.usesInvalidExport(type, invalidExports)) {
            failed.add(name);
            return Optional.empty();
        }
        boolean value = AnnotationValueScan.holdsUnresolvedValue(type, manifests.supportedAnnotationTypes());
        boolean unresolved = value || handed.contains(name) && AwaitedTypes.taken(type);
        if ((unresolved || awaiting) && !round.processingOver() && handed.contains(name)) {
            deferred.add(name);
            return idle && !value ? ahead(type, name) : Optional.empty();
        }
        return conclude(type, name, unresolved);
    }

    /**
     * The model of a machine that waits still for a type, whose companion is written with what is known of it. What is
     * wrong with the machine, and whether it is verified or failed, is left for the round that resolves it, or for the
     * last one.
     */
    private Optional<MachineModel> ahead(TypeElement type, TypeName name) {
        diagnostics.quietly(() -> conclude(type, name, false));
        Optional<MachineModel> model = Optional.ofNullable(models.remove(name));
        failed.remove(name);
        verified.remove(name);
        return model;
    }

    /**
     * Builds the machine {@code type} named {@code name} and keeps what comes of it: its model, or that it failed, as
     * one with an {@code unresolved} part does.
     */
    private Optional<MachineModel> conclude(TypeElement type, TypeName name, boolean unresolved) {
        Optional<MachineModel> model = build(type, !withheld.contains(name) && !unresolved);
        if (model.isEmpty() || withheld.contains(name) || runtimeNames.refused(name) || unresolved) {
            failed.add(name);
            return Optional.empty();
        }
        return keepAndGenerate(type, name, model.get());
    }

    /**
     * Keeps {@code model}, the model of the machine {@code type} named {@code name}, for the whole compilation and,
     * for a machine some round handed to the processor, emits its companion, which counts the machine as verified
     * and is written unless an export does not hold. A companion that would write a name its scope takes is refused,
     * as {@link CompanionScope} decides, and so is the model: the machine failed.
     */
    private Optional<MachineModel> keepAndGenerate(TypeElement type, TypeName name, MachineModel model) {
        Optional<Emitted> companion = handed.contains(name)
                ? Optional.of(MachineGenerator.emit(model, invocations)) : Optional.empty();
        if (companion.isPresent() && !scope.admits(type, MachineGenerator.qualifiedName(model).simpleName(), Set.of(),
                MachineGenerator.FIXED_FIELDS, companion.get().written())) {
            failed.add(name);
            return Optional.empty();
        }
        models.put(name, model);
        if (companion.isPresent()) {
            verified.add(name);
            if (invalidExports.isEmpty()) {
                write(MachineGenerator.qualifiedName(model), companion.get(), type);
            }
        }
        return Optional.of(model);
    }

    /**
     * The model of {@code type}, read with the vocabulary generated for it; {@code complete} is false for a machine
     * whose graph misses vocabulary of its own: written where no builder reads it, or on the facade of another
     * machine, whose builder refuses it, or holding a value of its own declarations that javac did not resolve. A
     * compilation whose manifest could not be trusted has no vocabulary to read anything with, and has already said
     * so once as {@code SG602}.
     */
    private Optional<MachineModel> build(TypeElement type, boolean complete) {
        return typed.flatMap((TypedMachineModelBuilder builder) -> builder.build(type, complete));
    }

    /**
     * Publishes the provisional index of this compilation, once, in the round that ends it, unless this processor
     * reported an error, {@code round.errorRaised()} says the round before raised one or the exports still wait for a
     * type no round brought, which javac refuses: what a compilation that failed exports is not known. An error javac
     * reports once processing is over, such as one in a generated source or in a value of an annotation this processor
     * does not claim, comes after the publication and does not undo it; a value of a handed machine's own declarations
     * that no round resolved kept that machine from being verified, which keeps the index from being published.
     */
    private void publish(RoundEnvironment round) {
        if (!round.processingOver() || round.errorRaised() || diagnostics.errors() > 0 || awaiting) {
            return;
        }
        manifests.manifest().ifPresent((CompileManifest manifest) ->
                indexes.publish(manifest, Set.copyOf(verified), Set.copyOf(handed),
                        Set.copyOf(generated.keySet())));
    }

    /**
     * Writes one generated source, and only once: the Filer refuses a name it has already created a file for. Once
     * the source is written, the companion's scope checks what it writes against the types of its package that a
     * later round brings; a companion whose source could not be written is reported as {@code SG599}, and nothing
     * is checked against it. One written ahead stands, and is reported as {@code SG599} if the type the machine waited
     * for makes it another one.
     */
    private void write(TypeName qualifiedName, Emitted companion, TypeElement origin) {
        Emitted ahead = generated.putIfAbsent(qualifiedName, companion);
        if (ahead != null) {
            if (!ahead.source().equals(companion.source())) {
                diagnostics.error(DiagnosticCode.SG599, "could not write " + qualifiedName + " again: a type it depends"
                        + " on came after it was written", origin);
            }
            return;
        }
        try {
            sources.write(qualifiedName, companion.source(), origin);
        } catch (IOException e) {
            diagnostics.error(DiagnosticCode.SG599, "could not write " + qualifiedName + ": " + e.getMessage(), origin);
            return;
        }
        scope.wrote(qualifiedName, origin, companion.written());
    }
}
