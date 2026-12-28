package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.emit.SymbolNames;
import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.CheckModel;
import io.github.graphmaquina.processor.model.ChoiceModel;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.OperationModel;
import io.github.graphmaquina.processor.model.Property;
import io.github.graphmaquina.processor.model.RecoveryModel;
import io.github.graphmaquina.processor.model.RuleKind;
import io.github.graphmaquina.processor.model.RuleModel;
import io.github.graphmaquina.processor.model.SubmachineModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import io.github.graphmaquina.processor.model.WatchModel;
import io.github.graphmaquina.processor.model.WatchOwner;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;

/**
 * Emits {@code <Interface>Runtime}, whose name {@link SymbolNames#runtimeName} derives from the interface's simple
 * name normalized to PascalCase: the graph factory built with the typed graph DSL, its collaborator-free twin
 * {@code structure()}, and the facade that implements the interface.
 *
 * <p>The companion is marked {@code @GeneratedCompanion}, which this processor owns, and suppresses the
 * {@code deprecation} and {@code removal} warnings of the members it calls and the {@code rawtypes} warnings of the
 * types it writes back: the author deprecates a bound member, or declares a raw operation input or an entity that is
 * an inner class of a generic class, used raw, in the sources they own and cannot suppress what a generated file says
 * about it, and a build that compiles that file with {@code -Xlint:all -Werror} fails on such a warning.</p>
 *
 * <p>Every public member it declares, but the operations and the methods of {@code Machine} it implements, whose
 * comments {@code javadoc} inherits from the facade, carries a documentation comment with the tags its signature
 * calls for, as {@link SourceWriter#javadoc} writes it: the key, the constructor, {@code graph(...)},
 * {@code structure()}, the methods that implement a check, whose comment says what they ask and that they run
 * nothing, and the methods that implement a choice, whose comment says what they run or ask.</p>
 *
 * <p>Each recovery rule of an edge becomes one {@code recover} call of that edge, in declaration order, after its
 * {@code failsOn} calls and before its hook: {@code recover(K.class, id)} for a rule that lists no throwable type,
 * {@code recover(K.class, id, A.class)} for a rule that lists one, and
 * {@code recover(K.class, id, List.of(A.class, B.class))} for a rule that lists more, for which the companion claims
 * {@code java.util.List} through {@link Names}, as it does for an automatic order and for a choice.</p>
 *
 * <p>Each sub-machine of the model becomes one {@code submachine} call, after the watches, in declaration order, with
 * one {@code exit} call per declared exit and then {@code endSubmachine()}. Its child's definition is a parameter of
 * {@code graph(...)}: one per distinct child, in order of first appearance, before the classes with instance members.
 * A child over the machine's own entity takes the DSL's overload without lookups; any other takes a lambda that reads
 * the {@code child} property of the machine's entity, and one that reads the {@code parent} property of the child's
 * entity or calls the {@code parentLookup}. Both properties return an {@code Optional} already, as the DSL takes them.
 * </p>
 *
 * <p>{@code graph(...)} declares the graph on the builder {@code StateGraph.define(KEY)} returns, one statement per
 * declaration, in the order the DSL takes them: the initial state, the terminals, the cycle allowances, the policies,
 * the rejections, each edge from each of its origins, the watches and the sub-machines. Each statement hands the
 * builder to the chain of its declaration and keeps the builder that chain returns, so no chain is longer than one
 * declaration's: javac attributes a chain recursively, one level per call. A graph of more than
 * {@value #DECLARATIONS_PER_METHOD} declarations is declared by the private methods {@code graphPart1},
 * {@code graphPart2}, …, of that many statements at most, which take the builder and the parameters of
 * {@code graph(...)} and return the builder, so that no method outgrows the 64 KB of code a method may hold. They are
 * named {@code graphPart} followed by their number, with as many underscores after {@code graphPart} as it takes for
 * no such name to be one of a method the facade declares or inherits. The builder's variable is named {@code graph},
 * suffixed as any variable is.</p>
 *
 * <p>{@code structure()}, written right after {@code graph(...)} and its private methods, takes no parameter and makes
 * the same declarations, as {@link GraphStatements} describes: each child's definition is that child's companion's
 * own {@code structure()}, and an instance member of a class with instance members is called on the receiver
 * {@code UnboundCollaborator.of} returns, which throws when the callable runs. A graph of more than
 * {@value #DECLARATIONS_PER_METHOD} declarations is declared by the private methods {@code structurePart1},
 * {@code structurePart2}, …, which take the builder and the definition of each child, which {@code structure()} reads
 * once into a variable named as the parameter of {@code graph(...)} that takes it, and are named as the ones of
 * {@code graph(...)} are. The
 * companion claims {@code UnboundCollaborator} through {@link Names} only when the machine binds a class with instance
 * members, and the companion of each child it binds.</p>
 *
 * <p>Each check of the model becomes one method, after the operations, in declaration order. It refuses its null
 * arguments as an operation does, then returns {@code stateMachine.eligibility(entity, ID)}, or
 * {@code stateMachine.eligibility(entity, ID, input)} when the check has an input, which a primitive one reaches
 * boxed, since the state machine takes it as an {@code Object}. A check executes nothing and opens no edge, so the
 * graph is the one its operations declare. The companion claims {@code Eligibility} through {@link Names} only when
 * the facade declares a check.</p>
 *
 * <p>Each choice of the model becomes one method, after the checks, in declaration order. It refuses its null
 * arguments as an operation does, then returns {@code stateMachine.choose(entity, List.of(A, B))}, or
 * {@code stateMachine.chooseEligibility(entity, List.of(A, B))} for a choice that returns a
 * {@code ChoiceEligibility}, with its candidates in the order its {@code Choice} names them, and the input after them
 * when it has one, which a primitive one reaches boxed. A choice opens no edge, so the graph is the one its edges
 * declare. The companion claims {@code List} through {@link Names} when the facade declares a choice, and
 * {@code ChoiceEligibility} only when one of them returns it.</p>
 *
 * <p>Types are written along two paths. The types the companion names itself, its {@code java.lang} ones included, are
 * written as {@link Names} decides from what the companion's scope already holds, the member types it inherits from the
 * facade among them: by their simple name where that name resolves to them, qualified otherwise. The types an
 * operation, a check or a choice takes as its input, the parameter types that pin a bound overload, the {@code failsOn}
 * classes, and the kind and the throwable classes of each recovery rule are written by {@link TypeSource}, every
 * declared type in them by its qualified name, together with their type annotations. A qualified name starts with a
 * package or, for a type of the unnamed package, with the top-level type it is or is nested in, which is the whole name
 * of a top-level one. A type of the companion's scope takes that first segment wherever it heads a name; a field of
 * that scope takes it, or a simple name, only where an expression reads it: as the qualifier of a member the companion
 * calls or reads, or in an enum constant an annotation value names. So {@link #emit} answers, beside the source, every
 * first segment and simple name the companion writes and which of them an expression reads, and the processor refuses,
 * as {@code SG603} and before writing it, a facade whose companion would write one that its scope takes.</p>
 *
 * <p>Variables are named after the types they hold, or after their role, but for the parameters of an operation, a
 * check or a choice, which take the names the facade's method declares them with. The parameter that takes the
 * definition of a child is the decapitalized simple name of the child's facade followed by {@code Graph}. The parameter
 * that takes the entity anywhere else is its decapitalized simple name; when that name is a keyword, or a name the
 * companion already uses, it is that name followed by {@code Entity}, and by the smallest numeric suffix from {@code 2}
 * that frees it should that be used as well: an entity {@code Case} is taken as {@code caseEntity}. Every other
 * variable whose name is a keyword, is taken by another variable in scope, or is an identifier the file writes at the
 * head of a type reference gets the smallest numeric suffix from {@code 2} that frees it: a host {@code Default} is
 * taken as {@code default2}. So does a declared parameter of an operation, a check or a choice whose name the companion
 * already uses, as its field's or that of a variable of another of its methods: a parameter {@code stateMachine} is
 * taken as {@code stateMachine2}. An operation, a check and a choice refuse a null entity, and a null input of a
 * reference type, with a {@code NullPointerException} that names the parameter as the facade declares it. So no
 * variable the companion declares obscures a type or a package it names.</p>
 *
 * <p>A bound method or an accessor the companion calls may declare a checked exception, which no functional
 * interface of the DSL declares. The lambda then makes the call in a block that catches what it throws, as
 * {@link BoundInvocation#caught} decides, and throws it on unchanged through a private static method of the companion,
 * so the engine receives what the method threw and routes it as it routes a checked exception thrown without being
 * declared. That method is named {@code rethrow}, followed by the smallest numeric suffix from {@code 2} that frees
 * the name when the facade declares or inherits a method of that name; the catch parameter is named {@code failure},
 * suffixed like a variable. A companion that makes no such call declares no such method.</p>
 */
public final class MachineGenerator {

    /** The field every companion declares with the key of its machine: it is part of the companion's public API. */
    static final VariableName KEY = new VariableName("KEY");

    /** The fields the companion declares under a name it does not choose. */
    public static final Set<VariableName> FIXED_FIELDS = Set.of(KEY);

    /**
     * The most declarations one method of the companion makes on the graph's builder: a graph of more is declared by
     * private methods of at most this many statements each, so that no method outgrows the 64 KB of code a method may
     * hold.
     */
    static final int DECLARATIONS_PER_METHOD = 100;

    private MachineGenerator() { }

    public static TypeName qualifiedName(MachineModel model) {
        return ElementNames.companionOf(model.types().facade());
    }

    /** The name the runtime gives the machine {@code types} in its messages, as its {@code MachineKey} prints. */
    static MachineName runtimeName(MachineTypes types) {
        return new MachineName(types.entityName() + "/" + types.statesName());
    }

    /**
     * What {@link TypeSource} writes in the companion of {@code model}: the inputs of the operations, of the checks and
     * of the choices, the types that pin an overload, the {@code failsOn} classes, the kind and the throwable
     * classes of every recovery rule, and the classes each guard propagates.
     */
    private static Written rendered(MachineModel model, BoundInvocation invocations) {
        List<TypeMirror> sources = new ArrayList<>();
        for (OperationModel operation : model.operations()) {
            operation.inputType().ifPresent(sources::add);
        }
        for (CheckModel check : model.checks()) {
            check.inputType().ifPresent(sources::add);
        }
        for (ChoiceModel choice : model.choices()) {
            choice.inputType().ifPresent(sources::add);
        }
        for (TransitionModel transition : model.allTransitions()) {
            sources.addAll(transition.failsOn());
            for (RecoveryModel recovery : transition.recoveries()) {
                sources.add(recovery.kind());
                sources.addAll(recovery.failsOn());
            }
            for (Binding guard : transition.guards()) {
                sources.addAll(guard.propagates());
            }
        }
        for (Binding binding : bindings(model)) {
            sources.addAll(invocations.casts(binding));
        }
        Written written = new Written(Map.of(), Map.of(), Map.of(), Map.of());
        for (TypeMirror type : sources) {
            written = written.and(TypeSource.written(type));
        }
        return written;
    }

    /**
     * The companion of {@code model}, with what it writes at the head of its names: the names {@link Names} writes,
     * those an expression reads among them, and what {@link TypeSource} writes. The processor checks the latter
     * against the companion's scope before it writes the source.
     */
    public static Emitted emit(MachineModel model, BoundInvocation invocations) {
        Names names = names(model, invocations);
        Written rendered = rendered(model, invocations);
        MachineVariables variables = MachineVariables.of(model, names.written().and(rendered),
                !caught(model, invocations).isEmpty(), invocations.elements());
        SpelledName facade = names.of(model.types().facade());
        SpelledName objects = names.qualifier(CompanionTypes.OBJECTS);
        SourceWriter out = new SourceWriter();
        openCompanion(out, names, qualifiedName(model), "Generated companion of "
                + JavaSyntax.renderLink(facade) + ": builds its graph and implements its facade.", facade);
        fieldsAndConstructor(model, names, variables, objects, out);
        GraphStatements.graph(model, names, variables, invocations, out);
        GraphStatements.structure(model, names, variables, invocations, out);
        for (OperationModel operation : model.operations()) {
            operation(model, names, variables, objects, operation, out);
        }
        for (CheckModel check : model.checks()) {
            check(model, names, variables, objects, check, out);
        }
        for (ChoiceModel choice : model.choices()) {
            choice(model, names, variables, objects, choice, out);
        }
        SelectorGenerator.write(model, names, objects, out);
        delegations(model, names, variables, out);
        variables.rethrow().ifPresent((Rethrow rethrow) -> rethrow.write(out, names));
        out.close();
        return new Emitted(out.toString(), names.written().and(rendered));
    }

    /**
     * Opens the source of a companion, a machine's or a set's: its package and its imports, its documentation
     * comment, which says {@code summary} and that the file is not to be edited, the annotations every companion
     * carries, {@code @GeneratedCompanion} and {@code @SuppressWarnings}, whose names {@code names} claims, and the
     * declaration of the class {@code companion}, which implements {@code implemented}.
     */
    static void openCompanion(SourceWriter out, Names names, TypeName companion, String summary,
                              SpelledName implemented) {
        out.packageDeclaration(companion.topLevelPackage());
        for (TypeName type : names.imports()) {
            out.line(JavaSyntax.renderImport(type));
        }
        out.blank();
        out.line("/** " + summary + " Do not edit. */");
        out.annotation(names.of(SharedTypeNames.GENERATED_COMPANION));
        out.annotation(names.of(SharedTypeNames.SUPPRESS_WARNINGS), "{\"deprecation\", \"removal\", \"rawtypes\"}");
        out.openClass(companion.simpleName() + " implements " + implemented, Modifier.PUBLIC, Modifier.FINAL);
        out.blank();
    }

    /**
     * The key of the machine, the field that holds the state machine, and the constructor that takes it, which
     * refuses a null one through {@code objects}, the way the companion writes {@code java.util.Objects}.
     */
    private static void fieldsAndConstructor(MachineModel model, Names names, MachineVariables variables,
                                             SpelledName objects, SourceWriter out) {
        String generics = renderTypeArguments(model.types(), names);
        VariableName machine = variables.machine();
        out.javadoc("The key of the machine: its entity, state and transition classes.", List.of());
        out.line(names.of(CompanionTypes.MACHINE_KEY) + generics + " " + KEY + " = "
                + JavaText.keyExpression(names, model.types()) + ";", Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL);
        out.blank();
        out.line(names.of(CompanionTypes.STATE_MACHINE) + generics + " " + machine + ";",
                Modifier.PRIVATE, Modifier.FINAL);
        out.blank();
        out.javadoc("Implements the facade over the given state machine, which every method of it calls.",
                List.of(new DocTag.Param(machine, "the state machine of the facade")));
        out.open(qualifiedName(model).simpleName() + "(" + names.of(CompanionTypes.STATE_MACHINE)
                + generics + " " + machine + ")", Modifier.PUBLIC);
        out.line(JavaText.fieldExpression(machine) + " = " + JavaText.nonNullExpression(objects, machine, machine)
                + ";");
        out.close();
        out.blank();
    }

    /**
     * The method that implements {@code operation}: it refuses a null entity, and a null input of a reference type,
     * through {@code objects}, then executes the operation's transition on the state machine.
     */
    private static void operation(MachineModel model, Names names, MachineVariables variables, SpelledName objects,
                                  OperationModel operation, SourceWriter out) {
        SpelledName e = names.of(model.types().entityElement());
        Parameters parameters = Parameters.of(variables, operation.entityParameter(), operation.inputParameter(),
                operation.inputType());
        out.blank();
        out.annotation(names.of(CompanionTypes.OVERRIDE));
        out.open(names.of(CompanionTypes.OUTCOME) + renderTypeArguments(model.types(), names) + " "
                + operation.name() + "(" + e + " " + parameters.entity() + parameters.declaration() + ")",
                Modifier.PUBLIC);
        parameters.refuseNull(objects, out);
        out.returns(variables.machine() + ".execute(" + parameters.entity() + ", "
                + names.constantExpression(model.types(), operation.transitionId())
                + parameters.argumentsSource() + ")");
        out.close();
    }

    /**
     * The method that implements {@code check}: it refuses a null entity, and a null input of a reference type,
     * through {@code objects}, then asks the state machine whether the check's transition would be admitted, with the
     * input when the check has one. Its parameters take the names an operation's do, and its documentation comment
     * says what it asks and that it runs nothing; that of a gate's check says that only a check asks the gate.
     */
    private static void check(MachineModel model, Names names, MachineVariables variables, SpelledName objects,
                              CheckModel check, SourceWriter out) {
        SpelledName e = names.of(model.types().entityElement());
        Parameters parameters = Parameters.of(variables, check.entityParameter(), check.inputParameter(),
                check.inputType());
        VariableName target = parameters.entity();
        String transition = names.constantExpression(model.types(), check.transitionId());
        List<DocTag> tags = new ArrayList<>();
        tags.add(new DocTag.Param(target, "the entity to check"));
        parameters.input().ifPresent((VariableName name) -> tags.add(new DocTag.Param(name,
                check.gate() ? "the input the gate's guards read" : "the input of the operation")));
        tags.add(new DocTag.Return("the answer: eligible, or ineligible with the reason"));
        out.blank();
        out.javadoc("Asks whether " + JavaSyntax.renderCode(transition) + " would be admitted for "
                + JavaSyntax.renderCode(target.value()) + " in the state it is in now, " + (check.gate()
                        ? "as the gate's guards and its state's policy decide, the only way the gate is asked"
                        : "as the operation that executes it would decide")
                + ", without running it" + CallEffect.ASKS.describe() + ".", tags);
        out.annotation(names.of(CompanionTypes.OVERRIDE));
        out.open(names.of(CompanionTypes.ELIGIBILITY) + renderTypeArguments(model.types(), names)
                + " " + check.name() + "(" + e + " " + target + parameters.declaration() + ")", Modifier.PUBLIC);
        parameters.refuseNull(objects, out);
        out.returns(variables.machine() + ".eligibility(" + target + ", " + transition
                + parameters.argumentsSource() + ")");
        out.close();
    }

    /**
     * The method that implements {@code choice}: it refuses a null entity, and a null input of a reference type,
     * through {@code objects}, then hands the choice's candidates, in their order, to the state machine's
     * {@code choose}, or to its {@code chooseEligibility} for a choice that returns a {@code ChoiceEligibility}, with
     * the input when the choice has one. Its parameters take the names an operation's do, and its documentation
     * comment says what it runs or asks.
     */
    private static void choice(MachineModel model, Names names, MachineVariables variables, SpelledName objects,
                               ChoiceModel choice, SourceWriter out) {
        SpelledName e = names.of(model.types().entityElement());
        Parameters parameters = Parameters.of(variables, choice.entityParameter(), choice.inputParameter(),
                choice.inputType());
        VariableName target = parameters.entity();
        List<String> candidates = new ArrayList<>();
        for (TransitionName candidate : choice.candidates()) {
            candidates.add(JavaSyntax.renderCode(names.constantExpression(model.types(), candidate)));
        }
        String named = String.join(", ", candidates);
        String entity = JavaSyntax.renderCode(target.value());
        List<DocTag> tags = new ArrayList<>();
        tags.add(new DocTag.Param(target, "the entity of the choice"));
        parameters.input().ifPresent((VariableName name) ->
                tags.add(new DocTag.Param(name, "the input of the choice")));
        tags.add(new DocTag.Return(choice.check()
                ? "the answer: the candidate chosen, with the refusals of the candidates before it, or the refusal of"
                        + " every candidate"
                : "the outcome: applied or failed, with the candidate that ran as its requested transition, or ignored"
                        + " with the refusal of every candidate when none is admitted"));
        out.blank();
        out.javadoc((choice.check()
                ? "Asks which of " + named + " a choice would run for " + entity
                        + " in the state it is in now, trying them in this order, without running it"
                        + CallEffect.ASKS.describe()
                : "Runs, as one call, the first of " + named + " that is admitted for " + entity
                        + " in the state it is in now, trying them in this order" + CallEffect.RUNS.describe())
                + ".", tags);
        out.annotation(names.of(CompanionTypes.OVERRIDE));
        out.open(names.of(choice.check() ? CompanionTypes.CHOICE_ELIGIBILITY : CompanionTypes.OUTCOME)
                + renderTypeArguments(model.types(), names) + " " + choice.name() + "(" + e + " " + target
                + parameters.declaration() + ")", Modifier.PUBLIC);
        parameters.refuseNull(objects, out);
        out.returns(variables.machine() + (choice.check() ? ".chooseEligibility(" : ".choose(") + target
                + ", " + GraphStatements.identifiersExpression(names, model.types(), choice.candidates())
                + parameters.argumentsSource() + ")");
        out.close();
    }

    /**
     * The parameters of a method that implements an operation, a check or a choice, as the companion declares them: the
     * entity under {@code entity}, and the input, when the method has one, under {@code input}, each taken from the
     * name the facade's method declares it with, {@code declaredEntity} and {@code declaredInput}, by the smallest
     * numeric suffix from {@code 2} that frees it should the companion use the name already. {@code inputType} is the
     * type javac resolved for the input.
     */
    private record Parameters(VariableName declaredEntity, VariableName entity, Optional<VariableName> declaredInput,
                              Optional<VariableName> input, Optional<TypeMirror> inputType) {

        /**
         * The parameters for the names {@code entityParameter} and {@code inputParameter} the facade declares, which
         * take a name no other variable of the companion has: the entity first, then the input.
         */
        static Parameters of(MachineVariables variables, VariableName entityParameter,
                             Optional<VariableName> inputParameter, Optional<TypeMirror> inputType) {
            Set<VariableName> declared = new LinkedHashSet<>(variables.reserved());
            VariableName entity = VariableNames.unique(entityParameter, declared);
            Optional<VariableName> input = inputParameter.map((VariableName name) ->
                    VariableNames.unique(name, declared));
            return new Parameters(entityParameter, entity, inputParameter, input, inputType);
        }

        /** {@code , Type input}, to follow the entity in the declaration of the method; nothing without an input. */
        String declaration() {
            return inputType.map((TypeMirror type) -> ", " + TypeSource.render(type) + " " + input.orElseThrow())
                    .orElse("");
        }

        /** {@code , input}, to follow the entity in a call; nothing without an input. */
        String argumentsSource() {
            return input.map((VariableName name) -> ", " + name).orElse("");
        }

        /**
         * Writes the refusal of a null entity, and of a null input of a reference type, through {@code objects}, with
         * the names the facade declares; a primitive input cannot be null.
         */
        void refuseNull(SpelledName objects, SourceWriter out) {
            out.line(JavaText.nonNullExpression(objects, entity, declaredEntity) + ";");
            if (inputType.filter((TypeMirror type) -> !type.getKind().isPrimitive()).isPresent()) {
                out.line(JavaText.nonNullExpression(objects, input.orElseThrow(), declaredInput.orElseThrow()) + ";");
            }
        }
    }

    /**
     * The methods of {@code Machine} the companion implements by handing the call to the state machine:
     * {@code definition()}, {@code reevaluate(...)}, {@code advance(...)}, {@code transitionsFrom(...)} and
     * {@code async(...)}.
     */
    private static void delegations(MachineModel model, Names names, MachineVariables variables, SourceWriter out) {
        SpelledName e = names.of(model.types().entityElement());
        SpelledName s = names.of(model.types().statesElement());
        SpelledName t = names.of(model.types().transitionsElement());
        String generics = renderTypeArguments(model.types(), names);
        VariableName machine = variables.machine();
        VariableName entity = variables.entity();
        override(out, names, renderDefinitionType(model.types(), names) + " definition()"
                + JavaText.returnBody(machine + ".definition()"));
        override(out, names, names.of(CompanionTypes.OUTCOME) + generics + " reevaluate(" + e + " " + entity + ")"
                + JavaText.returnBody(machine + ".reevaluate(" + entity + ")"));
        override(out, names, names.of(CompanionTypes.OUTCOME) + generics + " advance(" + e + " " + entity + ")"
                + JavaText.returnBody(machine + ".advance(" + entity + ")"));
        override(out, names, names.of(CompanionTypes.SET) + "<" + t + "> transitionsFrom(" + s + " "
                + variables.state() + ")"
                + JavaText.returnBody(machine + ".transitionsFrom(" + variables.state() + ")"));
        String result = "<R> ";
        override(out, names, result + names.of(CompanionTypes.COMPLETABLE_FUTURE) + result + "async("
                + names.of(CompanionTypes.SUPPLIER) + result + variables.call() + ")"
                + JavaText.returnBody(machine + ".supplyAsync(" + variables.call() + ")"));
    }

    /**
     * Writes {@code declaration}, the public method of a companion, body included, that implements one its facade or
     * its set inherits or declares, on one line after a blank one.
     */
    static void override(SourceWriter out, Names names, String declaration) {
        out.blank();
        out.annotation(names.of(CompanionTypes.OVERRIDE));
        out.line(declaration, Modifier.PUBLIC);
    }

    /** How the companion of {@code model} writes its types, from what it claims and what its scope holds already. */
    private static Names names(MachineModel model, BoundInvocation invocations) {
        TypeElement facade = model.types().facade();
        return new Names(model.packageName(), types(model, invocations),
                Names.Scope.of(invocations.elements(), model.packageName(), facade, Map.of()));
    }

    /**
     * The types the lambdas of the companion of {@code model} catch, in the order they first appear: one for each
     * call to a bound method, an exported lookup included, to a watch's peers or owner reader, or to a sub-machine's
     * child or parent reader that declares a checked exception, as {@link BoundInvocation#caught} decides; none when
     * no call does.
     */
    private static Set<TypeName> caught(MachineModel model, BoundInvocation invocations) {
        Set<TypeName> caught = new LinkedHashSet<>();
        for (Binding binding : bindings(model)) {
            invocations.caught(binding).ifPresent(caught::add);
        }
        for (WatchModel watch : model.watches()) {
            invocations.caught(watch.peers().accessor()).ifPresent(caught::add);
            if (watch.owner() instanceof WatchOwner.Read read) {
                invocations.caught(read.property().accessor()).ifPresent(caught::add);
            }
        }
        for (SubmachineModel submachine : model.submachines()) {
            for (Optional<Property> property : List.of(submachine.childOf(), submachine.parentOf())) {
                property.flatMap((Property read) -> invocations.caught(read.accessor())).ifPresent(caught::add);
            }
        }
        return caught;
    }

    /**
     * Every binding the companion calls: the edges' actions, guards and hooks, the watches' conditions and owner
     * lookups, and the sub-machines' parent lookups.
     */
    private static List<Binding> bindings(MachineModel model) {
        List<Binding> bindings = new ArrayList<>();
        for (TransitionModel transition : model.allTransitions()) {
            bindings.addAll(transition.bindings());
        }
        for (WatchModel watch : model.watches()) {
            bindings.addAll(watch.bindings());
        }
        for (SubmachineModel submachine : model.submachines()) {
            submachine.parentLookup().ifPresent(bindings::add);
        }
        return bindings;
    }

    /**
     * {@code <E, S, T>}: the entity, state and transition types of the machine {@code types}, as this file writes
     * them.
     */
    static String renderTypeArguments(MachineTypes types, Names names) {
        return "<" + names.of(types.entityElement()) + ", " + names.of(types.statesElement()) + ", "
                + names.of(types.transitionsElement()) + ">";
    }

    /** {@code GraphDefinition<E, S, T>} for the machine {@code types}, as this file writes it. */
    static String renderDefinitionType(MachineTypes types, Names names) {
        return names.of(CompanionTypes.GRAPH_DEFINITION) + renderTypeArguments(types, names);
    }

    /**
     * Every type the companion writes through {@link Names}, each with the package that declares it, in the order it
     * claims them: its own first, then the fixed ones, {@code Eligibility} and {@code IllegalArgumentException} among
     * them for the selector every companion writes, then the types of the watched peers and of the children, then
     * {@code Duration}, {@code Optional}, {@code WatchCondition}, {@code List}, {@code ChoiceEligibility} and
     * {@code AutomaticChain} where an edge, a watch, a recovery rule that lists two throwable types or more, a guard
     * that declares the types it propagates, an automatic order, a choice or a chain that runs only on advance needs
     * them, then the type of the name of each kind of callback the graph declares,
     * then the machine's entity, state and transition types, the enum of its reasons and the model's other types,
     * then, where a lambda catches what a call throws, {@code Throwable} and the types the lambdas catch.
     */
    private static Map<TypeName, PackageName> types(MachineModel model, BoundInvocation invocations) {
        Map<TypeName, PackageName> types = new LinkedHashMap<>();
        Names.claim(types, model.types().facade());
        Names.claim(types, qualifiedName(model));
        for (TypeName fixed : List.of(CompanionTypes.GRAPH_DEFINITION, CompanionTypes.MACHINE_KEY,
                CompanionTypes.OUTCOME, CompanionTypes.STATE_MACHINE, CompanionTypes.STATE_GRAPH,
                CompanionTypes.GRAPH_BUILDER, CompanionTypes.OBJECTS, CompanionTypes.SET,
                CompanionTypes.COMPLETABLE_FUTURE, CompanionTypes.SUPPLIER, SharedTypeNames.GENERATED_COMPANION,
                SharedTypeNames.SUPPRESS_WARNINGS, CompanionTypes.OVERRIDE, CompanionTypes.ELIGIBILITY,
                CompanionTypes.ILLEGAL_ARGUMENT)) {
            Names.claim(types, fixed);
        }
        for (WatchModel watch : model.watches()) {
            claimMachineTypes(types, watch.peer());
        }
        for (MachineTypes child : model.children()) {
            claimMachineTypes(types, child);
            Names.claim(types, ElementNames.companionOf(child.facade()));
        }
        claimWhereNeeded(types, model);
        claimCallbackNames(types, model);
        claimMachineTypes(types, model.types());
        model.reasonTypes().forEach((TypeElement reasons) -> Names.claim(types, reasons));
        for (TypeElement dependency : model.instanceDependencies()) {
            Names.claim(types, dependency);
        }
        if (!model.instanceDependencies().isEmpty()) {
            Names.claim(types, CompanionTypes.UNBOUND_COLLABORATOR);
        }
        for (Binding binding : bindings(model)) {
            if (binding.isStatic()) {
                Names.claim(types, binding.owner());
            }
        }
        claimCaught(types, caught(model, invocations));
        return types;
    }

    /** Claims in {@code types} the entity, the state and the transition types of the machine {@code machine}. */
    static void claimMachineTypes(Map<TypeName, PackageName> types, MachineTypes machine) {
        Names.claim(types, machine.entityElement());
        Names.claim(types, machine.statesElement());
        Names.claim(types, machine.transitionsElement());
    }

    /**
     * Claims in {@code types}, in this order, {@code Duration} when an edge of {@code model} has a timeout,
     * {@code Optional} when the owner reader of a watch returns the owner itself, {@code WatchCondition} when a watch
     * has a built-in rule, {@code List} when {@link #needsList} says so, {@code ChoiceEligibility} when the facade
     * declares a choice that returns one and {@code AutomaticChain} when the graph chains only on advance.
     */
    private static void claimWhereNeeded(Map<TypeName, PackageName> types, MachineModel model) {
        boolean anyTimeout = false;
        boolean anyPlainOwner = false;
        boolean anyBuiltIn = false;
        boolean anyTypeList = needsList(model);
        for (TransitionModel transition : model.allTransitions()) {
            anyTimeout |= transition.timeout().isPresent();
        }
        for (WatchModel watch : model.watches()) {
            anyPlainOwner |= watch.owner() instanceof WatchOwner.Read read && !read.optional();
            for (RuleModel rule : watch.rules()) {
                anyBuiltIn |= rule.kind() != RuleKind.CONDITION;
            }
        }
        if (anyTimeout) {
            Names.claim(types, CompanionTypes.DURATION);
        }
        if (anyPlainOwner) {
            Names.claim(types, CompanionTypes.OPTIONAL);
        }
        if (anyBuiltIn) {
            Names.claim(types, CompanionTypes.WATCH_CONDITION);
        }
        if (anyTypeList) {
            Names.claim(types, CompanionTypes.LIST);
        }
        if (model.choices().stream().anyMatch(ChoiceModel::check)) {
            Names.claim(types, CompanionTypes.CHOICE_ELIGIBILITY);
        }
        if (GraphStatements.declaresChain(model)) {
            Names.claim(types, SharedTypeNames.AUTOMATIC_CHAIN);
        }
    }

    /**
     * Claims in {@code types}, in this order, {@code ActionName}, {@code GuardName}, {@code HookName} and
     * {@code ConditionName}, each when the graph of {@code model} declares a callback of its kind.
     */
    private static void claimCallbackNames(Map<TypeName, PackageName> types, MachineModel model) {
        List<TransitionModel> transitions = model.allTransitions();
        if (transitions.stream().anyMatch((TransitionModel transition) -> transition.name().isPresent())) {
            Names.claim(types, CompanionTypes.ACTION_NAME);
        }
        if (transitions.stream().anyMatch((TransitionModel transition) -> !transition.guards().isEmpty())) {
            Names.claim(types, CompanionTypes.GUARD_NAME);
        }
        if (transitions.stream().anyMatch((TransitionModel transition) -> transition.afterCommit().isPresent())) {
            Names.claim(types, CompanionTypes.HOOK_NAME);
        }
        if (model.watches().stream().flatMap((WatchModel watch) -> watch.rules().stream())
                .anyMatch((RuleModel rule) -> rule.kind() == RuleKind.CONDITION)) {
            Names.claim(types, CompanionTypes.CONDITION_NAME);
        }
    }

    /**
     * Whether the companion writes {@code List}: a recovery rule lists two throwable types or more, a guard declares
     * the types it propagates, the graph declares an automatic order or the facade declares a choice.
     */
    private static boolean needsList(MachineModel model) {
        if (!model.automaticOrders().isEmpty() || !model.choices().isEmpty()) {
            return true;
        }
        for (TransitionModel transition : model.allTransitions()) {
            for (RecoveryModel recovery : transition.recoveries()) {
                if (recovery.failsOn().size() > 1) {
                    return true;
                }
            }
            for (Binding guard : transition.guards()) {
                if (!guard.propagates().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Claims in {@code types} {@code Throwable}, which the method that throws on takes, then each type of
     * {@code caught}; nothing when {@code caught} is empty.
     */
    static void claimCaught(Map<TypeName, PackageName> types, Set<TypeName> caught) {
        if (caught.isEmpty()) {
            return;
        }
        Names.claim(types, CompanionTypes.THROWABLE);
        for (TypeName type : caught) {
            Names.claim(types, type);
        }
    }

    /**
     * {@code (parameters) -> call}, or, when {@code caught} names what the call throws that the lambda may not, a
     * block that makes the call and catches that, to throw it on unchanged as {@code rethrow} does. {@code returns} is
     * false where the functional interface returns nothing, and the block then makes the call as a statement.
     */
    static String lambdaExpression(String parametersSource, String callExpression, Optional<SpelledName> caught,
                                   boolean returns, Optional<Rethrow> rethrow) {
        return "(" + parametersSource + ") -> " + caught.map((SpelledName type) -> rethrow.orElseThrow()
                .catchingBody(returns ? JavaText.returnStatement(callExpression) : callExpression + ";", type))
                .orElse(callExpression);
    }
}
