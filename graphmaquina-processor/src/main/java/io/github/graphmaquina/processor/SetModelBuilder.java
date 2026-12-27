package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.GenerateGraphApi;
import io.github.graphmaquina.annotation.StateGraphs;
import io.github.graphmaquina.api.Machines;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.processor.gen.BoundInvocation;
import io.github.graphmaquina.processor.gen.SetGenerator;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineAccessor;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.SetModel;
import io.github.graphmaquina.processor.model.SubmachineModel;
import io.github.graphmaquina.processor.model.WatchModel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import lombok.RequiredArgsConstructor;

/**
 * Turns a @StateGraphs interface into a {@link SetModel}: one accessor per machine, every watched peer and every
 * sub-machine inside the set.
 *
 * <p>An accessor is read from the set's own declarations, which is what the companion implements, so one the set
 * inherits from another interface is refused. A method of {@code Machines}, {@code AutoCloseable} or
 * {@code Object} that the set declares again, or inherits again from another interface, is no accessor: the
 * companion writes or inherits it already, and no redeclaration can narrow their results, which are {@code void},
 * primitive or the final {@code String}. Each machine must also be one the generated set can hold and build: a
 * second machine over the same entity and state enum is refused, as the registry would refuse it, and so is a
 * machine whose types the set's package cannot name. Once nothing else is wrong with the set, an instance method it
 * declares or inherits, an accessor or not, that has the signature of the companion's own static
 * {@code builder(...)} is refused too.</p>
 *
 * <p>A machine is named by its own marker, {@code @GenerateGraphApi}, and by nothing else: an accessor that
 * returns anything else returns no machine of this library. Building a machine's model is the caller's work,
 * not this builder's; here a machine that failed is only a set that is not generated.</p>
 */
@RequiredArgsConstructor
final class SetModelBuilder {

    /** The types whose methods a set's companion implements whatever the set declares. */
    private static final List<Class<?>> BUILT_IN = List.of(Machines.class, AutoCloseable.class, Object.class);

    private final Annotations annotations;
    private final Signatures signatures;
    private final Diagnostics diagnostics;
    private final BoundInvocation invocations;

    /**
     * What the accessors a set declares itself hold: the machines they return that the set can hold, in declaration
     * order, whether the set declares any accessor at all, refused or not, and whether one of them returns a machine
     * that failed, whose reason was reported already.
     */
    private record DeclaredAccessors(List<MachineAccessor> accessors, boolean any, boolean silent) { }

    /** What a registry holds one machine for: an entity and the state enum its state is written with. */
    private record WrittenState(TypeName entity, TypeName states) { }

    /**
     * {@code machines} resolves a machine to its model, or empty, with the reason already reported: when that type
     * has errors, or as {@code SG602} at the set when the index of this compilation names it but no round handed it
     * to the processor.
     */
    Optional<SetModel> build(TypeElement type, Function<TypeElement, Optional<MachineModel>> machines) {
        int before = diagnostics.errors();
        AnnotationMirror set = annotations.find(type, StateGraphs.class).orElseThrow();
        if (!isTopLevelMachines(type, set)) {
            return Optional.empty();
        }
        Set<TypeName> seen = new LinkedHashSet<>();
        DeclaredAccessors declared = declaredAccessors(type, machines, seen);
        boolean anyAccessor = declared.any();
        if (refuseInheritedAccessors(type, set, seen)) {
            anyAccessor = true;
        }
        if (!anyAccessor) {
            // An accessor that was declared and refused has said why already; only a set without one says this.
            diagnostics.error(DiagnosticCode.SG510, type.getSimpleName() + " declares no machine: add one accessor per"
                    + " @GenerateGraphApi interface", type, set);
        }
        checkPeersInSet(type, set, declared.accessors(), seen);
        SetModel model = new SetModel(type, ElementNames.packageOf(type), declared.accessors());
        if (declared.silent() || diagnostics.errors() > before) {
            return Optional.empty();
        }
        checkBuilder(type, set, model);
        return diagnostics.errors() > before ? Optional.empty() : Optional.of(model);
    }

    /**
     * Reads every accessor the set {@code type} declares itself, noting in {@code seen} each machine one of them
     * returns, which {@code machines} resolves: an accessor whose machine the set cannot hold is refused as
     * {@code SG510}.
     */
    private DeclaredAccessors declaredAccessors(TypeElement type,
                                                Function<TypeElement, Optional<MachineModel>> machines,
                                                Set<TypeName> seen) {
        List<MachineAccessor> accessors = new ArrayList<>();
        Map<WrittenState, ExecutableElement> writers = new LinkedHashMap<>();
        boolean silent = false;
        boolean anyAccessor = false;
        for (Element member : type.getEnclosedElements()) {
            if (!isAccessorCandidate(member, type)) {
                continue;
            }
            anyAccessor = true;
            ExecutableElement method = (ExecutableElement) member;
            Optional<TypeElement> machineType = accessedMachine(method, type, seen);
            if (machineType.isEmpty()) {
                continue;
            }
            Optional<MachineModel> model = machines.apply(machineType.get());
            if (model.isEmpty()) {
                silent = true;
                continue;
            }
            if (writesItsOwnState(method, model.get(), writers) && reachable(method, model.get(), type)) {
                accessors.add(new MachineAccessor(ElementNames.member(method), model.get()));
            }
        }
        return new DeclaredAccessors(accessors, anyAccessor, silent);
    }

    /**
     * Whether {@code type} is a top-level interface extending {@code Machines}; {@code SG502} at {@code set}, its
     * {@code @StateGraphs}, otherwise.
     */
    private boolean isTopLevelMachines(TypeElement type, AnnotationMirror set) {
        if (type.getNestingKind() != NestingKind.TOP_LEVEL) {
            diagnostics.error(DiagnosticCode.SG502,
                    type.getSimpleName() + " must be a top-level interface extending Machines:"
                    + " the generated companion lives next to it in the package", type, set);
            return false;
        }
        if (type.getKind() != ElementKind.INTERFACE || !signatures.subtype(type.asType(), Machines.class)) {
            diagnostics.error(DiagnosticCode.SG502,
                    type.getSimpleName() + " must be an interface extending Machines", type, set);
            return false;
        }
        return true;
    }

    /**
     * Whether {@code member} of the set {@code type} is to be read as an accessor: an abstract instance method that
     * redeclares no method of {@code Machines}, {@code AutoCloseable} or {@code Object}.
     */
    private boolean isAccessorCandidate(Element member, TypeElement type) {
        if (member.getKind() != ElementKind.METHOD) {
            return false;
        }
        ExecutableElement method = (ExecutableElement) member;
        if (method.isDefault() || method.getModifiers().contains(Modifier.STATIC)
                || method.getModifiers().contains(Modifier.PRIVATE)) {
            return false;
        }
        // A redeclaration of close(), toString(), equals or hashCode, which the companion writes or inherits.
        return signatures.overridden(method, type, BUILT_IN).isEmpty();
    }

    /**
     * The machine the accessor {@code method} of the set {@code type} returns, noted in {@code seen}; empty after
     * {@code SG510} when the accessor takes a parameter or returns no {@code @GenerateGraphApi} interface, or when an
     * earlier accessor returns the same machine.
     */
    private Optional<TypeElement> accessedMachine(ExecutableElement method, TypeElement type, Set<TypeName> seen) {
        TypeMirror returned = method.getReturnType();
        Optional<TypeElement> machineType = Optional.empty();
        if (returned instanceof DeclaredType declared && isMachine(declared.asElement())) {
            machineType = Optional.of((TypeElement) declared.asElement());
        }
        if (!method.getParameters().isEmpty() || machineType.isEmpty()) {
            diagnostics.error(DiagnosticCode.SG510,
                    method.getSimpleName() + " must be a no-argument accessor returning a"
                    + " @GenerateGraphApi interface", method);
            return Optional.empty();
        }
        if (!seen.add(ElementNames.type(machineType.get()))) {
            diagnostics.error(DiagnosticCode.SG510, machineType.get().getSimpleName() + " appears twice in "
                    + type.getSimpleName(), method);
            return Optional.empty();
        }
        return machineType;
    }

    /**
     * {@code SG510} at {@code set} for every abstract method the set {@code type} inherits rather than declares,
     * which the companion would not implement, and whether there is any. The machine such a method returns is noted
     * in {@code seen} all the same.
     */
    private boolean refuseInheritedAccessors(TypeElement type, AnnotationMirror set, Set<TypeName> seen) {
        boolean any = false;
        for (ExecutableElement inherited : signatures.inheritedAbstract(type, BUILT_IN)) {
            any = true;
            diagnostics.error(DiagnosticCode.SG510, type.getSimpleName() + " inherits the abstract method "
                    + inherited.getSimpleName() + " from "
                    + ((TypeElement) inherited.getEnclosingElement()).getQualifiedName() + ", which the"
                    + " generated companion would not implement: declare every accessor on " + type.getSimpleName()
                    + " itself", type, set);
            if (inherited.getReturnType() instanceof DeclaredType returned && isMachine(returned.asElement())) {
                // The machine it returns is named by the set all the same: a watch of it is not missing too.
                seen.add(ElementNames.type((TypeElement) returned.asElement()));
            }
        }
        return any;
    }

    /**
     * {@code SG510} at {@code set} for every watch of a machine of {@code accessors} whose peer is not in the set
     * {@code type}, and {@code SG806} for every sub-machine whose child is not; {@code seen} holds the machines the
     * set names.
     */
    private void checkPeersInSet(TypeElement type, AnnotationMirror set, List<MachineAccessor> accessors,
                                 Set<TypeName> seen) {
        for (MachineAccessor accessor : accessors) {
            for (WatchModel watch : accessor.machine().watches()) {
                if (!seen.contains(ElementNames.type(watch.peer().facade()))) {
                    diagnostics.error(DiagnosticCode.SG510,
                            "the watch of "
                            + EdgeTexts.describeState(ElementNames.machine(accessor.machine().types().facade()),
                                    watch.state())
                            + " points to " + watch.peer().facade().getSimpleName() + ", which is not in "
                            + type.getSimpleName(), type, set);
                }
            }
            for (SubmachineModel submachine : accessor.machine().submachines()) {
                if (!seen.contains(ElementNames.type(submachine.child().facade()))) {
                    diagnostics.error(DiagnosticCode.SG806,
                            "the sub-machine of "
                            + EdgeTexts.describeState(ElementNames.machine(accessor.machine().types().facade()),
                                    submachine.state()) + " is " + submachine.child().facade().getSimpleName()
                            + ", which is not in " + type.getSimpleName(), type, set);
                }
            }
        }
    }

    /**
     * SG510 unless {@code machine} is the first machine of the set to write the state of its entity with its
     * state enum: a registry refuses a second machine over the same entity and state enum, whether its transition
     * catalogue is another one or the same, so a set that holds both could never be built. {@code writers} maps
     * each entity and state enum already written to the accessor that writes them.
     */
    private boolean writesItsOwnState(ExecutableElement method, MachineModel machine,
                                      Map<WrittenState, ExecutableElement> writers) {
        WrittenState written = new WrittenState(ElementNames.type(machine.types().entityElement()),
                ElementNames.type(machine.types().statesElement()));
        ExecutableElement previous = writers.putIfAbsent(written, method);
        if (previous == null) {
            return true;
        }
        diagnostics.error(DiagnosticCode.SG510, method.getSimpleName() + " holds " + machine.facadeName()
                + ", which writes the state of " + machine.types().entityName() + " with "
                + machine.types().statesName() + " as "
                + previous.getSimpleName() + " already does: a registry holds one machine per entity and state enum,"
                + " whatever its transitions", method);
        return false;
    }

    /**
     * Whether the companion of {@code set}, generated in the set's package, can name every type it builds
     * {@code machine} with: the machine's entity and enums, the classes with instance members the machine is
     * built from, and the parameter type its state writer's argument is pinned to. {@code SG510} otherwise,
     * naming each type that package cannot access.
     */
    private boolean reachable(ExecutableElement method, MachineModel machine, TypeElement set) {
        PackageName packageName = ElementNames.packageOf(set);
        Set<TypeName> inaccessible = new LinkedHashSet<>();
        for (TypeMirror type
                : List.of(machine.types().entity(), machine.types().states(), machine.types().transitions())) {
            inaccessible.addAll(Accessibility.inaccessible(type, packageName));
        }
        for (TypeElement dependency : machine.instanceDependencies()) {
            inaccessible.addAll(Accessibility.inaccessible(dependency, packageName));
        }
        for (TypeMirror cast : invocations.casts(SetGenerator.writer(machine))) {
            inaccessible.addAll(Accessibility.inaccessible(cast, packageName));
        }
        if (inaccessible.isEmpty()) {
            return true;
        }
        diagnostics.error(DiagnosticCode.SG510,
                method.getSimpleName() + " holds " + machine.types().facade().getQualifiedName()
                + ", which the companion of " + set.getSimpleName() + " builds with "
                + Accessibility.joinNames(inaccessible) + ", which " + packageName.describe()
                + ", where that companion is generated, cannot access: make "
                + (inaccessible.size() == 1 ? "it" : "them") + " public, or declare the set in the package of "
                + machine.facadeName(), method);
        return false;
    }

    /**
     * SG510 for an instance method of the set, abstract or default, declared or inherited, that the companion's own
     * static {@code builder(...)} would clash with, as {@link Signatures#clashing} finds it: one named
     * {@code builder} taking what that {@code builder(...)} takes, the timeout shared by the set's asynchronous
     * machines when it has any, then every class with instance members its machines use. javac would refuse the
     * companion. A method the set declares is reported where it is declared, as an accessor when it is abstract, and
     * one it only inherits at the set, with the interface that declares it. With any other parameters, the two are
     * overloads and both are declared. {@link StructuralChecks#checkGraphFactory} refuses the facade's counterpart.
     *
     * <p>It runs on a set without any other error, the only one whose companion's {@code builder(...)} is known:
     * fixing another error, a machine that failed or an accessor refused or missing, can add the timeout or a class
     * to it. The message names the companion, {@code <Set>Runtime}, or names it through the set when the set's name
     * has no PascalCase form: such a set, refused as {@code SG603} before it is built, is checked all the same.</p>
     */
    private void checkBuilder(TypeElement type, AnnotationMirror set, SetModel model) {
        List<TypeMirror> parameters = new ArrayList<>();
        if (model.hasAsync()) {
            parameters.add(signatures.declared(Duration.class));
        }
        for (TypeElement dependency : model.dependencies()) {
            parameters.add(dependency.asType());
        }
        List<ExecutableElement> clashing = signatures.clashing(type, SetGenerator.BUILDER_FACTORY, parameters);
        if (clashing.isEmpty()) {
            return;
        }
        String takes;
        if (parameters.isEmpty()) {
            takes = "no parameter for a set without asynchronous machines and without instance dependencies";
        } else if (!model.hasAsync()) {
            takes = "every class with instance members the set's machines use";
        } else if (model.dependencies().isEmpty()) {
            takes = "the timeout shared by the set's asynchronous machines";
        } else {
            takes = "the timeout shared by the set's asynchronous machines, then every class with instance members its"
                    + " machines use";
        }
        String builder = StructuralChecks.describeFactory(SetGenerator.BUILDER_FACTORY, parameters);
        String companion = StructuralChecks.describeCompanion(model.setName());
        for (ExecutableElement method : clashing) {
            if (method.getEnclosingElement().equals(type)) {
                diagnostics.error(DiagnosticCode.SG510,
                        builder + " is the static " + builder + " " + companion + " declares, which"
                        + " takes " + takes + ": give the " + (method.isDefault() ? "method" : "accessor")
                        + " another name", method);
                return;
            }
        }
        diagnostics.error(DiagnosticCode.SG510, type.getSimpleName() + " inherits " + builder + " from "
                + ((TypeElement) clashing.get(0).getEnclosingElement()).getQualifiedName() + ", but " + companion
                + " declares a static " + builder + ", which takes " + takes + ": give that method another name",
                type, set);
    }

    /** Whether {@code element} declares a graph this library generates an API for. */
    private boolean isMachine(Element element) {
        return annotations.find(element, GenerateGraphApi.class).isPresent();
    }
}
