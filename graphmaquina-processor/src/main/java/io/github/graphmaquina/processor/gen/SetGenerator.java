package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.annotation.internal.CompanionMethod;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.emit.SymbolNames;
import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineAccessor;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.Property;
import io.github.graphmaquina.processor.model.SetModel;
import io.github.graphmaquina.runtime.StateMachines;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;

/**
 * Emits {@code <Set>Runtime}, named by {@link SymbolNames#runtimeName} as a machine's companion is: a builder that
 * assembles the registry from the machines' companions and hands out the facades.
 *
 * <p>Like a machine's companion, it is marked {@code @GeneratedCompanion} and suppresses the {@code deprecation}
 * and {@code removal} warnings of the members it calls and the {@code rawtypes} warnings of the types it writes,
 * it writes its types and suffixes its variables as {@link MachineGenerator} describes, its own {@code Builder}
 * counted among the member types of its scope, and it throws on a checked exception that a state or identity
 * accessor declares as that class describes, naming its method after the methods the set declares or inherits; a
 * variable is named after its role, after the accessor it serves, or after the class a parameter of
 * {@code builder(...)} takes. {@link #emit} answers, beside the source, what the processor checks against that
 * scope before writing it.</p>
 *
 * <p>Its {@code Builder} mirrors {@code MachineRegistry.Builder} and {@code StateMachines.Builder}: it creates them
 * when it is created and hands every setting to them as soon as it is given, so a setting they refuse is refused where
 * it is given, observers add up in the order they are given, and the builder is single-use. The state and the identity
 * of each machine are read and written by lambdas that call the very accessors the property selected, never by a method
 * reference, which would also consider a static overload of the same name.</p>
 *
 * <p>The definition of a machine that another machine of the set binds as a sub-machine is built once, before the
 * definition of any machine that binds it, into a local variable of the {@code Builder}'s constructor named after its
 * accessor and followed by {@code Graph}. That one instance is what {@code StateMachines.from(...)} takes for the
 * child and what the {@code graph(...)} of each of its parents takes, as the registry requires. The shared timeout
 * goes to the machines {@link SetModel#asynchronous} names, and {@code asyncTimeout(Machine.class, Duration)}
 * accepts those only.</p>
 *
 * <p>Every public member it declares, but the methods it overrides, whose comments {@code javadoc} inherits, carries
 * a documentation comment with the tags its signature calls for, as {@link SourceWriter#javadoc} writes it.</p>
 */
public final class SetGenerator {

    /** The member type every set companion declares, which starts and configures it: part of its public API. */
    private static final SimpleName BUILDER = new SimpleName("Builder");

    /** The member types the set companion declares itself. */
    public static final Set<SimpleName> MEMBER_TYPES = Set.of(BUILDER);

    /** The static method of the companion that starts a {@code Builder}: part of its public API. */
    public static final MemberName BUILDER_FACTORY = new MemberName("builder");

    /** The type of the builder of one machine, a member of {@code StateMachines}, which ends the variable of each. */
    private static final SimpleName MACHINE_BUILDER = TypeName.of(StateMachines.Builder.class).simpleName();

    /** The private method of the {@code Builder} that refuses any use once {@code build()} has succeeded. */
    private static final MemberName CHECK_UNUSED = new MemberName("checkUnused");

    /**
     * A setting the {@code Builder} takes through the method of its name and hands on through one of the same name: to
     * the builder of each machine, or to the registry's.
     */
    private enum Setting {
        ASYNC_TIMEOUT, ASYNC_EXECUTOR, RECORD_TRAIL, CLOCK, MAX_CASCADE_DEPTH, MAX_WATCH_CHAIN, MAX_AUTOMATIC_CHAIN,
        OBSERVER;

        MemberName method() {
            return MemberName.of(this);
        }

        /** Hands the setting to {@code builder} with {@code arguments}. */
        String handStatement(VariableName builder, VariableName... arguments) {
            return builder + "." + method() + "(" + VariableNames.joinNames(List.of(arguments)) + ");";
        }
    }

    /**
     * What the {@code Builder}'s methods declare: their parameters and the local variable of {@code build()}. Each is
     * named by its role, suffixed when another variable of the companion has that name; a null argument is refused by
     * the role's own name.
     */
    private enum Setter {
        MACHINE, TIMEOUT, EXECUTOR, CLOCK, DEPTH, CHAIN, OBSERVER, BUILT;

        VariableName usualName() {
            return new VariableName(name().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * The doc text of the {@code Builder}'s {@code recordTrail()}: what {@code StateMachines.Builder.recordTrail()}
     * says of one machine, said of the set.
     */
    private static final String RECORD_TRAIL_JAVADOC =
            "Records the trail of every call through the set on the set's clock,"
            + " the one clock(InstantSource) gives or InstantSource.system(), by calling recordTrail() on the"
            + " StateMachines.Builder of every machine of the set. The root machine of a call decides for the whole"
            + " call, so every root call made through the set records its trail, the peers it cascades to and the exits"
            + " of sub-machines its steps run included, and so does each watch reaction, a call of its own that its own"
            + " machine, one of the set, decides. The flow such a call hands out, in its outcome or in its failure,"
            + " lists in trail() each hop and each sub-machine start the call took, each at the instant that clock read"
            + " right after the call took it, then the rejection or the failure that ended the call, at the instant it"
            + " ended. A call that records its trail creates its flow when its step starts, so it hands out its flow,"
            + " with the root entity and the trail, even when none of its steps or hooks wrote to it; an ignored"
            + " outcome hands out the empty flow: a reevaluation that selects no edge and an advance whose state has no"
            + " automatic edge run no step, and an advance whose automatic edges were all refused, or a choice whose"
            + " candidates were all refused, wrote nothing. The clock is read on the thread running the call, once per"
            + " entry the call appends, an entry a rollback later drops included, so a clock that advances on each read"
            + " leaves a gap for each dropped entry. Anything but an Error that the clock throws, a checked exception"
            + " included, fails the call as what an identity function throws does: the entry it could not mark is left"
            + " out of the trail. When it throws while the call reads the instant of the Failed entry that ends a"
            + " failed call, whatever failed the call, the call's CallFailedException carries what it threw as"
            + " suppressed, unless it threw that very exception, and its trail ends without that entry; an"
            + " InterruptedException suppressed there interrupts the thread again, and an Error propagates. A clock"
            + " that answers null counts as one that throws a NullPointerException. A set built without recordTrail"
            + " keeps no mark.";

    /**
     * The doc text of the {@code Builder}'s {@code clock(InstantSource)}: what
     * {@code StateMachines.Builder.clock(InstantSource)} says of one machine, said of the set. It never names the
     * parameter: when another variable of the companion holds {@code clock}, the parameter takes another name.
     */
    private static final String CLOCK_JAVADOC =
            "Sets the clock of every machine of the set, by handing the given clock to the"
            + " StateMachines.Builder of every machine of the set; InstantSource.system() by default. The now() of a"
            + " guard's or an action's context reads it once per request: the first time a context of a root call or"
            + " of a check asks, and every later now() of the same call answers that same instant, in the steps it"
            + " cascades to, the exits its steps run and the checks its guards start. A check of its own, a choice"
            + " check for all its candidates, a watch reaction and each automatic attempt read it again, and a call"
            + " that never asks reads no clock. Anything but an Error that the clock throws, and a null instant,"
            + " refused with a NullPointerException, is thrown by now() to the guard or the action that asked. A set"
            + " that records its trail reads its trail on this clock too. A test can pass a clock it controls, such as"
            + " a java.time.Clock.";

    /** The {@code @return} tag of every {@code Builder} method that answers the builder itself. */
    private static final DocTag THIS_BUILDER = new DocTag.Return("this builder");

    private SetGenerator() { }

    /**
     * The names the set companion gives its variables, each one free of every identifier the file writes at the
     * head of a type reference and of every other variable in its scope.
     *
     * <p>{@code fields} names, by accessor, the private field that keeps each facade, and {@code registry} the one that
     * keeps the registry; {@code builders} names, by accessor, the field of the {@code Builder} that holds each
     * machine's own builder, beside {@code registryBuilder} and {@code used}. {@code parameters} maps the qualified
     * name of each parameter type of {@code builder(...)} to the parameter's name, the shared timeout first when the
     * set has one, whose name {@code timeout} holds as well, empty when it has none; {@code definitions} names, by
     * accessor, the local variable of the {@code Builder}'s constructor that holds the definition of each machine
     * another machine binds as a sub-machine; {@code entity} and {@code state} name the parameters of the accessor
     * lambdas, and {@code setters} holds what the {@code Builder}'s methods declare. {@code rethrow} is empty when no
     * accessor lambda catches anything.</p>
     */
    private record Variables(Map<MemberName, VariableName> fields, VariableName registry,
                             Map<MemberName, VariableName> builders, VariableName registryBuilder, VariableName used,
                             Map<TypeName, VariableName> parameters, Optional<VariableName> timeout,
                             Map<MemberName, VariableName> definitions, VariableName entity, VariableName state,
                             Map<Setter, VariableName> setters, Optional<Rethrow> rethrow) { }

    public static TypeName qualifiedName(SetModel model) {
        return ElementNames.companionOf(model.type());
    }

    /**
     * What {@link TypeSource} writes in the companion of {@code model}: the types that pin a state writer's
     * argument.
     */
    private static Written rendered(SetModel model, BoundInvocation invocations) {
        Written written = new Written(Map.of(), Map.of(), Map.of(), Map.of());
        for (MachineAccessor accessor : model.machines()) {
            for (TypeMirror cast : invocations.casts(writer(accessor.machine()))) {
                written = written.and(TypeSource.written(cast));
            }
        }
        return written;
    }

    /**
     * The companion of {@code model}, with what it writes at the head of its names, as
     * {@link MachineGenerator#emit} answers them for a machine.
     */
    public static Emitted emit(SetModel model, BoundInvocation invocations) {
        TypeName companion = qualifiedName(model);
        Names names = names(model, invocations);
        Written rendered = rendered(model, invocations);
        Variables variables = variables(model, names.written().and(rendered), invocations);
        SpelledName set = names.of(model.type());
        SourceWriter out = new SourceWriter();
        MachineGenerator.openCompanion(out, names, companion, "Generated set of " + JavaSyntax.renderLink(set)
                + ": builds the registry once and hands out the facades.", set);
        fieldsAndConstructor(model, names, variables, companion.simpleName(), out);
        List<String> parameterDeclarations = parameters(names, variables);
        builderFactory(model, variables, parameterDeclarations, out);
        builder(model, names, invocations, variables, parameterDeclarations, out);
        overrides(model, names, variables, out);
        variables.rethrow().ifPresent((Rethrow rethrow) -> rethrow.write(out, names));
        out.close();
        return new Emitted(out.toString(), names.written().and(rendered));
    }

    /**
     * The fields that keep the registry and the facade of each machine, and the private constructor that creates
     * each facade, the machine's companion, over the registry's machine of the companion's {@code KEY}.
     */
    private static void fieldsAndConstructor(SetModel model, Names names, Variables variables, SimpleName companion,
                                             SourceWriter out) {
        VariableName registry = variables.registry();
        out.line(names.of(CompanionTypes.MACHINE_REGISTRY) + " " + registry + ";", Modifier.PRIVATE, Modifier.FINAL);
        for (MachineAccessor accessor : model.machines()) {
            out.line(facadeName(accessor, names) + " "
                    + variables.fields().get(accessor.method()) + ";", Modifier.PRIVATE, Modifier.FINAL);
        }
        out.blank();
        out.open(companion + "(" + names.of(CompanionTypes.MACHINE_REGISTRY) + " " + registry + ")", Modifier.PRIVATE);
        out.line(JavaText.fieldExpression(registry) + " = " + registry + ";");
        for (MachineAccessor accessor : model.machines()) {
            out.line(JavaText.fieldExpression(variables.fields().get(accessor.method())) + " = "
                    + JavaText.newExpression(companionName(accessor, names), JavaText.machineExpression(registry,
                            companionQualifier(accessor, names) + "." + MachineGenerator.KEY)) + ";");
        }
        out.close();
        out.blank();
    }

    /**
     * The parameters of {@code builder(...)}, which the {@code Builder}'s constructor declares as well, each with its
     * type: the shared timeout first when the set has one, then every class with instance members.
     */
    private static List<String> parameters(Names names, Variables variables) {
        List<String> parameters = new ArrayList<>();
        for (Map.Entry<TypeName, VariableName> parameter : variables.parameters().entrySet()) {
            parameters.add(names.of(parameter.getKey()) + " " + parameter.getValue());
        }
        return parameters;
    }

    /**
     * The static {@code builder(...)}, which declares {@code parameterDeclarations} and starts a {@code Builder} over
     * them.
     */
    private static void builderFactory(SetModel model, Variables variables, List<String> parameterDeclarations,
                                       SourceWriter out) {
        List<DocTag> tags = new ArrayList<>();
        for (Map.Entry<TypeName, VariableName> parameter : variables.parameters().entrySet()) {
            boolean timeout = variables.timeout().filter(parameter.getValue()::equals).isPresent();
            tags.add(new DocTag.Param(parameter.getValue(), timeout
                    ? "the timeout shared by the asynchronous machines"
                    : "the " + JavaSyntax.renderCode(parameter.getKey().value())
                            + " whose instance members the machines call"));
        }
        tags.add(new DocTag.Return("a new builder of the set"));
        out.javadoc("Starts a builder of the set over every class with instance members the machines use"
                + (model.hasAsync() ? ", after the timeout shared by the asynchronous machines" : "") + ".", tags);
        out.open(BUILDER + " " + BUILDER_FACTORY + "("
                + String.join(", ", parameterDeclarations) + ")", Modifier.PUBLIC, Modifier.STATIC);
        out.returns(JavaText.newExpression(new SpelledName(BUILDER.value()),
                VariableNames.joinNames(variables.parameters().values())));
        out.close();
        out.blank();
    }

    /**
     * The methods of the set that the companion implements: each accessor, which hands out its machine's facade, and
     * {@code close()}, which closes the registry.
     */
    private static void overrides(SetModel model, Names names, Variables variables, SourceWriter out) {
        for (MachineAccessor accessor : model.machines()) {
            MachineGenerator.override(out, names, facadeName(accessor, names) + " " + accessor.method() + "()"
                    + JavaText.returnBody(variables.fields().get(accessor.method()).value()));
        }
        MachineGenerator.override(out, names, "void close() { " + variables.registry() + ".close(); }");
    }

    /**
     * The public {@code Builder}: its fields, its constructor, which takes {@code parameterDeclarations}, and its
     * methods, in the order the companion declares them.
     */
    private static void builder(SetModel model, Names names, BoundInvocation invocations, Variables variables,
                                List<String> parameterDeclarations, SourceWriter out) {
        SpelledName objects = names.qualifier(CompanionTypes.OBJECTS);
        out.line("/**");
        out.line(" * Mirrors MachineRegistry.Builder and StateMachines.Builder, which it creates with itself and "
                + "hands");
        out.line(" * every setting to as soon as it is given: what they refuse is refused where it is given, and");
        out.line(" * observers add up in the order they are given. Single-use and not thread-safe: once build()");
        out.line(" * succeeded, nothing is accepted.");
        out.line(" */");
        out.openClass(BUILDER.value(), Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL);
        out.blank();
        builderFields(model, names, variables, out);
        builderConstructor(model, names, invocations, variables, objects, parameterDeclarations, out);
        if (model.hasAsync()) {
            asyncTimeout(model, names, variables, objects, out);
        }
        asyncExecutor(model, names, variables, objects, out);
        recordTrail(model, names, variables, objects, out);
        registrySettings(names, variables, out);
        buildAndCheckUnused(model, names, variables, out);
        out.close();
    }

    /**
     * The fields of the {@code Builder}: the registry's builder, the builder of each machine, and whether
     * {@code build()} has succeeded.
     */
    private static void builderFields(SetModel model, Names names, Variables variables, SourceWriter out) {
        out.line(names.of(CompanionTypes.MACHINE_REGISTRY) + ".Builder "
                + variables.registryBuilder() + " = "
                + names.qualifier(CompanionTypes.MACHINE_REGISTRY) + ".builder();", Modifier.PRIVATE, Modifier.FINAL);
        for (MachineAccessor accessor : model.machines()) {
            out.line(machineBuilder(accessor.machine(), names) + " "
                    + variables.builders().get(accessor.method()) + ";", Modifier.PRIVATE, Modifier.FINAL);
        }
        out.line(RenderedType.of(boolean.class) + " " + variables.used() + ";", Modifier.PRIVATE);
        out.blank();
    }

    /**
     * The constructor of the {@code Builder}, which declares {@code parameterDeclarations} and refuses a null one
     * through {@code objects}, builds the definition of each machine another machine binds, children first, and then
     * the builder of each machine.
     */
    private static void builderConstructor(SetModel model, Names names, BoundInvocation invocations,
                                           Variables variables, SpelledName objects,
                                           List<String> parameterDeclarations, SourceWriter out) {
        out.open(BUILDER + "(" + String.join(", ", parameterDeclarations) + ")", Modifier.PRIVATE);
        for (VariableName name : variables.parameters().values()) {
            out.line(JavaText.nonNullExpression(objects, name, name) + ";");
        }
        for (MachineAccessor child : children(model)) {
            out.line(MachineGenerator.renderDefinitionType(child.machine().types(), names) + " "
                    + variables.definitions().get(child.method()) + " = " + graph(model, child, names, variables)
                    + ";");
        }
        for (MachineAccessor accessor : model.machines()) {
            machineBuilderStatements(model, accessor, names, invocations, variables, out);
        }
        out.close();
        out.blank();
    }

    /**
     * The statements of the {@code Builder}'s constructor that create the builder of the machine of
     * {@code accessor} over its definition and its state and identity lambdas, hand it the shared timeout when the
     * machine is asynchronous, and add it to the registry's builder.
     */
    private static void machineBuilderStatements(SetModel model, MachineAccessor accessor, Names names,
                                                 BoundInvocation invocations, Variables variables, SourceWriter out) {
        MachineModel machine = accessor.machine();
        VariableName builder = variables.builders().get(accessor.method());
        String definition = variables.definitions().containsKey(accessor.method())
                ? variables.definitions().get(accessor.method()).value() : graph(model, accessor, names, variables);
        out.line(JavaText.fieldExpression(builder) + " = " + names.qualifier(CompanionTypes.STATE_MACHINES) + ".from("
                + definition + ")");
        out.indent().indent();
        out.line(".state(" + accessors(machine, names, invocations, variables) + ")");
        out.line(".identity(" + reader(machine, machine.idGetter(), names, invocations, variables) + ")");
        out.line(".as(" + JavaSyntax.renderClassLiteral(facadeName(accessor, names)) + ");");
        out.outdent().outdent();
        if (model.asynchronous(machine)) {
            out.line(Setting.ASYNC_TIMEOUT.handStatement(builder, variables.timeout().orElseThrow()));
        }
        out.line(variables.registryBuilder() + ".add(" + builder + ");");
    }

    /**
     * The {@code Builder}'s {@code asyncTimeout(Class, Duration)}, which overrides the shared timeout for the
     * asynchronous machine it names and refuses, through {@code objects}, a null argument.
     */
    private static void asyncTimeout(SetModel model, Names names, Variables variables, SpelledName objects,
                                     SourceWriter out) {
        VariableName machine = variables.setters().get(Setter.MACHINE);
        VariableName timeout = variables.setters().get(Setter.TIMEOUT);
        out.javadoc("Overrides the shared timeout for one asynchronous machine: one whose own graph has an"
                + " asynchronous edge, or whose calls can run one implicitly, such as the exit of a sub-machine.",
                List.of(new DocTag.Param(machine, "the facade class of an asynchronous machine of the set"),
                        new DocTag.Param(timeout, "the timeout of that machine"), THIS_BUILDER));
        openSetter(Setting.ASYNC_TIMEOUT, names.of(CompanionTypes.CLASS) + "<? extends "
                + names.of(SharedTypeNames.MACHINE) + "<?, ?, ?>> " + machine + ", "
                + names.of(CompanionTypes.DURATION) + " " + timeout, out);
        refuseNull(Setter.MACHINE, variables, objects, out);
        refuseNull(Setter.TIMEOUT, variables, objects, out);
        for (MachineAccessor accessor : model.machines()) {
            if (model.asynchronous(accessor.machine())) {
                out.open(JavaText.ifSource(machine + ".equals("
                        + JavaSyntax.renderClassLiteral(facadeName(accessor, names)) + ")"));
                out.line(Setting.ASYNC_TIMEOUT.handStatement(variables.builders().get(accessor.method()), timeout));
                returnBuilder(out);
            }
        }
        out.throwsNew(names.of(CompanionTypes.ILLEGAL_ARGUMENT), machine + ".getSimpleName() + "
                + new StringLiteral(" is not an asynchronous machine of " + model.setName()));
        out.close();
        out.blank();
    }

    /** Refuses a null argument of {@code setter} through {@code objects}, naming its role. */
    private static void refuseNull(Setter setter, Variables variables, SpelledName objects, SourceWriter out) {
        out.line(JavaText.nonNullExpression(objects, variables.setters().get(setter), setter.usualName()) + ";");
    }

    /**
     * Opens the {@code Builder}'s method of {@code setting}, which takes {@code parameterDeclaration} and first refuses
     * a builder already used.
     */
    private static void openSetter(Setting setting, String parameterDeclaration, SourceWriter out) {
        out.open(BUILDER + " " + setting.method() + "(" + parameterDeclaration + ")", Modifier.PUBLIC);
        out.line(CHECK_UNUSED + "();");
    }

    /** Answers the {@code Builder} itself and closes the block that does. */
    private static void returnBuilder(SourceWriter out) {
        out.returns("this");
        out.close();
    }

    /**
     * The {@code Builder}'s {@code asyncExecutor(Executor)}, which hands the executor to the builder of every machine
     * and refuses, through {@code objects}, a null one.
     */
    private static void asyncExecutor(SetModel model, Names names, Variables variables, SpelledName objects,
                                      SourceWriter out) {
        VariableName executor = variables.setters().get(Setter.EXECUTOR);
        out.javadoc("Hands the given executor to the StateMachines.Builder of every machine of the set, whose calls"
                + " submitted through async(...) then run on it, as StateMachines.Builder.asyncExecutor(Executor)"
                + " describes.",
                List.of(new DocTag.Param(executor, "the executor of those calls"), THIS_BUILDER));
        openSetter(Setting.ASYNC_EXECUTOR, names.of(CompanionTypes.EXECUTOR) + " " + executor, out);
        refuseNull(Setter.EXECUTOR, variables, objects, out);
        for (MachineAccessor accessor : model.machines()) {
            out.line(Setting.ASYNC_EXECUTOR.handStatement(variables.builders().get(accessor.method()), executor));
        }
        returnBuilder(out);
        out.blank();
    }

    /**
     * The {@code Builder}'s {@code recordTrail()} and {@code clock(InstantSource)}, which hand the recording of the
     * trail, and the given clock, which the second refuses through {@code objects} when null, to the builder of every
     * machine.
     */
    private static void recordTrail(SetModel model, Names names, Variables variables, SpelledName objects,
                                    SourceWriter out) {
        out.javadoc(RECORD_TRAIL_JAVADOC, List.of(THIS_BUILDER));
        openSetter(Setting.RECORD_TRAIL, "", out);
        for (MachineAccessor accessor : model.machines()) {
            out.line(Setting.RECORD_TRAIL.handStatement(variables.builders().get(accessor.method())));
        }
        returnBuilder(out);
        out.blank();
        VariableName clock = variables.setters().get(Setter.CLOCK);
        out.javadoc(CLOCK_JAVADOC,
                List.of(new DocTag.Param(clock, "the clock of every machine of the set"), THIS_BUILDER));
        openSetter(Setting.CLOCK, names.of(CompanionTypes.INSTANT_SOURCE) + " " + clock, out);
        refuseNull(Setter.CLOCK, variables, objects, out);
        for (MachineAccessor accessor : model.machines()) {
            out.line(Setting.CLOCK.handStatement(variables.builders().get(accessor.method()), clock));
        }
        returnBuilder(out);
        out.blank();
    }

    /**
     * The settings the {@code Builder} hands to the registry's builder: the deepest cascade, the longest chain of
     * watch reactions, the longest chain of automatic attempts, and the observers.
     */
    private static void registrySettings(Names names, Variables variables, SourceWriter out) {
        VariableName registry = variables.registryBuilder();
        VariableName depth = variables.setters().get(Setter.DEPTH);
        VariableName chain = variables.setters().get(Setter.CHAIN);
        VariableName observer = variables.setters().get(Setter.OBSERVER);
        RenderedType bound = RenderedType.of(int.class);
        forward(Setting.MAX_CASCADE_DEPTH,
                "Bounds how deep a cascade may go, the root being at depth 0. The exit of a sub-machine counts at"
                + " its own depth: one level below the step that ended the child or, when the child stood in a terminal"
                + " state while its parent was still running the step that entered the bound state, one level below"
                + " that step. The default is 10, and a value below 1 is refused.",
                bound, new DocTag.Param(depth, "the deepest level a cascade may reach, at least 1"), registry, out);
        forward(Setting.MAX_WATCH_CHAIN,
                "Bounds how many watch reactions may follow one another; the default is 10, and a value below 1"
                + " is refused. A call that an after-commit hook starts is a new root, which this bound never counts:"
                + " the watch reactions it triggers begin a chain of their own, so hooks that keep starting calls recur"
                + " until the stack of the thread overflows, as MachineRegistry says.",
                bound, new DocTag.Param(chain, "how many watch reactions may follow one another, at least 1"), registry,
                out);
        forward(Setting.MAX_AUTOMATIC_CHAIN,
                "Bounds how many automatic attempts that commit something may follow one another on one path of"
                + " continuations from a call of the application; the default is 10, and a value below 1 is refused."
                + " The attempt past the bound that admits a candidate aborts before its action, writing nothing, with"
                + " an AutomaticChainExceededException. A call that an after-commit hook starts is a new root, which"
                + " this bound never counts.",
                bound, new DocTag.Param(chain, "how many automatic attempts may follow one another, at least 1"),
                registry, out);
        forward(Setting.OBSERVER,
                "Adds an observer of every call of the set; observers add up and are notified in the order they"
                + " are given.", new RenderedType(names.of(CompanionTypes.MACHINE_OBSERVER).value()),
                new DocTag.Param(observer, "the observer to add"), registry, out);
    }

    /**
     * The {@code Builder}'s {@code build()}, which builds the registry and the set over it, and its private
     * {@code checkUnused()}, which every other method calls first and which refuses any use once {@code build()} has
     * succeeded.
     */
    private static void buildAndCheckUnused(SetModel model, Names names, Variables variables, SourceWriter out) {
        VariableName built = variables.setters().get(Setter.BUILT);
        VariableName used = variables.used();
        SpelledName companion = names.of(qualifiedName(model));
        out.javadoc("Builds the registry of the machines and the set over it, which hands out their facades. Once it"
                + " succeeds, the builder accepts nothing more.", List.of(new DocTag.Return("the set")));
        out.open(names.of(model.type()) + " build()", Modifier.PUBLIC);
        out.line(CHECK_UNUSED + "();");
        out.line(companion + " " + built + " = "
                + JavaText.newExpression(companion, JavaText.buildExpression(variables.registryBuilder())) + ";");
        out.line(used + " = true;");
        out.returns(built.value());
        out.close();
        out.blank();
        out.line("/** Refuses any use once build() has succeeded: a built set is neither rebuilt nor reconfigured. */");
        out.open(RenderedType.of(void.class) + " " + CHECK_UNUSED + "()", Modifier.PRIVATE);
        out.open(JavaText.ifSource(used.value()));
        out.throwsNew(names.of(CompanionTypes.ILLEGAL_STATE), new StringLiteral("this "
                + qualifiedName(model).simpleName() + ".Builder was already used").toString());
        out.close();
        out.close();
    }

    /**
     * The method of {@code setting}, one the {@code Builder} hands to {@code registry}, the registry's builder, as soon
     * as it is given: documented by {@code javadoc}, with one parameter, {@code parameter}, a {@code type}.
     */
    private static void forward(Setting setting, String javadoc, RenderedType type, DocTag.Param parameter,
                                VariableName registry, SourceWriter out) {
        out.javadoc(javadoc, List.of(parameter, THIS_BUILDER));
        openSetter(setting, type + " " + parameter.name(), out);
        out.line(setting.handStatement(registry, parameter.name()));
        returnBuilder(out);
        out.blank();
    }

    /**
     * The machines of {@code model} that another machine of the set binds as a sub-machine, children before parents:
     * the order in which the {@code Builder} builds their definitions. Each machine comes after every machine it binds,
     * and otherwise in accessor order.
     */
    private static List<MachineAccessor> children(SetModel model) {
        Set<TypeName> bound = new LinkedHashSet<>();
        for (MachineAccessor accessor : model.machines()) {
            for (MachineTypes child : accessor.machine().children()) {
                bound.add(ElementNames.type(child.facade()));
            }
        }
        List<MachineAccessor> ordered = new ArrayList<>();
        Set<TypeName> visited = new LinkedHashSet<>();
        for (MachineAccessor accessor : model.machines()) {
            visit(model, accessor, bound, visited, ordered);
        }
        return ordered;
    }

    /** Adds the bound machines {@code accessor} reaches to {@code ordered}, each after the machines it binds. */
    private static void visit(SetModel model, MachineAccessor accessor, Set<TypeName> bound, Set<TypeName> visited,
                              List<MachineAccessor> ordered) {
        TypeName facade = ElementNames.type(accessor.machine().types().facade());
        if (!visited.add(facade)) {
            return;
        }
        for (MachineTypes child : accessor.machine().children()) {
            model.accessorOf(child.facade()).ifPresent((MachineAccessor held) ->
                    visit(model, held, bound, visited, ordered));
        }
        if (bound.contains(facade)) {
            ordered.add(accessor);
        }
    }

    /**
     * {@code <Machine>Runtime.graph(...)} for {@code accessor}: the definitions of the machines it binds, from the
     * local variables the {@code Builder}'s constructor holds them in, then its classes with instance members.
     */
    private static String graph(SetModel model, MachineAccessor accessor, Names names, Variables variables) {
        List<VariableName> arguments = new ArrayList<>();
        for (MachineTypes child : accessor.machine().children()) {
            arguments.add(variables.definitions().get(model.accessorOf(child.facade()).orElseThrow().method()));
        }
        for (TypeElement dependency : accessor.machine().instanceDependencies()) {
            arguments.add(variables.parameters().get(ElementNames.type(dependency)));
        }
        return companionQualifier(accessor, names) + "." + CompanionMethod.GRAPH + "("
                + VariableNames.joinNames(arguments) + ")";
    }

    /**
     * The state reader and writer of {@code machine} as two lambdas, each calling the accessor the property
     * selected; the writer's argument is pinned, as {@link BoundInvocation} decides, to the parameter type that
     * keeps that writer selected.
     */
    private static String accessors(MachineModel machine, Names names, BoundInvocation invocations,
                                    Variables variables) {
        SpelledName e = names.of(machine.types().entityElement());
        SpelledName s = names.of(machine.types().statesElement());
        VariableName entity = variables.entity();
        VariableName state = variables.state();
        Binding writer = writer(machine);
        return reader(machine, machine.stateGetter(), names, invocations, variables) + ", "
                + MachineGenerator.lambdaExpression(e + " " + entity + ", " + s + " " + state,
                        invocations.callExpression(writer, entity.value(), List.of(state)),
                        invocations.caught(writer).map(names::of), false, variables.rethrow());
    }

    /** A lambda that reads {@code property} from the entity of {@code machine} by calling its selected accessor. */
    private static String reader(MachineModel machine, Property property, Names names, BoundInvocation invocations,
                                 Variables variables) {
        SpelledName e = names.of(machine.types().entityElement());
        return MachineGenerator.lambdaExpression(e + " " + variables.entity(),
                invocations.callExpression(property.accessor(), variables.entity().value(), List.of()),
                invocations.caught(property.accessor()).map(names::of), true, variables.rethrow());
    }

    /**
     * The types the accessor lambdas of the companion of {@code model} catch, in the order they first appear: one
     * for each state reader, state writer or identity reader that declares a checked exception, as
     * {@link BoundInvocation#caught} decides; none when no accessor does.
     */
    private static Set<TypeName> caught(SetModel model, BoundInvocation invocations) {
        Set<TypeName> caught = new LinkedHashSet<>();
        for (MachineAccessor accessor : model.machines()) {
            MachineModel machine = accessor.machine();
            for (Binding binding : List.of(machine.stateGetter().accessor(), writer(machine),
                    machine.idGetter().accessor())) {
                invocations.caught(binding).ifPresent(caught::add);
            }
        }
        return caught;
    }

    /**
     * The selected state writer of {@code machine}, with the state the set's lambda hands it as the static type of
     * its one argument, which is what decides whether the call must pin that argument's type.
     */
    public static Binding writer(MachineModel machine) {
        Binding setter = machine.stateSetter().accessor();
        return new Binding(setter.owner(), setter.method(), setter.effectiveType(), setter.role(),
                List.of(machine.types().states()), false, false);
    }

    /** {@code StateMachines.Builder<E, S, T>} for {@code machine}, as this file writes it. */
    private static String machineBuilder(MachineModel machine, Names names) {
        return names.of(CompanionTypes.STATE_MACHINES) + "." + MACHINE_BUILDER
                + MachineGenerator.renderTypeArguments(machine.types(), names);
    }

    /**
     * Allocates every variable of the companion. A field takes its name before anything its class declares
     * inside a method, a parameter before the lambdas of its method, and nothing takes an identifier the file
     * writes at the head of a type reference: so nothing a nested scope declares hides what that scope reads,
     * and no field named after an accessor collides with a field the companion needs for itself.
     */
    private static Variables variables(SetModel model, Written written, BoundInvocation invocations) {
        Set<VariableName> taken = VariableNames.obscuring(written);
        Map<MemberName, VariableName> fields = new LinkedHashMap<>();
        for (MachineAccessor accessor : model.machines()) {
            fields.put(accessor.method(), VariableNames.unique(accessor.method().value(), taken));
        }
        VariableName registry = VariableNames.unique(CompanionVariable.MACHINE_REGISTRY, taken);
        VariableName registryBuilder = VariableNames.unique(CompanionVariable.REGISTRY, taken);
        Map<MemberName, VariableName> builders = new LinkedHashMap<>();
        for (MachineAccessor accessor : model.machines()) {
            builders.put(accessor.method(), VariableNames.unique(accessor.method().value() + MACHINE_BUILDER, taken));
        }
        VariableName used = VariableNames.unique(CompanionVariable.USED, taken);
        Map<TypeName, VariableName> parameters = new LinkedHashMap<>();
        Optional<VariableName> timeout = model.hasAsync()
                ? Optional.of(VariableNames.unique(CompanionVariable.ASYNC_TIMEOUT, taken)) : Optional.empty();
        timeout.ifPresent((VariableName name) -> parameters.put(CompanionTypes.DURATION, name));
        Map<TypeName, VariableName> dependencies = VariableNames.parameters(model.dependencies(), taken);
        parameters.putAll(dependencies);
        taken.addAll(dependencies.values());
        Map<MemberName, VariableName> definitions = new LinkedHashMap<>();
        for (MachineAccessor child : children(model)) {
            definitions.put(child.method(), VariableNames.definition(new VariableName(child.method().value()), taken));
        }
        VariableName entity = VariableNames.unique(CompanionVariable.ENTITY, taken);
        VariableName state = VariableNames.unique(CompanionVariable.STATE, taken);
        Optional<Rethrow> rethrow = caught(model, invocations).isEmpty() ? Optional.empty()
                : Optional.of(Rethrow.of(model.type(), taken, invocations.elements()));
        return new Variables(fields, registry, builders, registryBuilder, used, parameters, timeout, definitions,
                entity, state, setterNames(taken), rethrow);
    }

    /**
     * The name of each {@link Setter}: its usual one, suffixed as it takes to be free of what {@code taken} holds,
     * which none of them joins.
     */
    private static Map<Setter, VariableName> setterNames(Set<VariableName> taken) {
        Map<Setter, VariableName> setters = new EnumMap<>(Setter.class);
        for (Setter setter : Setter.values()) {
            setters.put(setter, VariableNames.unique(setter.usualName(), new LinkedHashSet<>(taken)));
        }
        return setters;
    }

    /**
     * How the set companion writes its types, from what it claims and what its scope holds already, its own Builder
     * included.
     */
    private static Names names(SetModel model, BoundInvocation invocations) {
        return new Names(model.packageName(), types(model, invocations), Names.Scope.of(invocations.elements(),
                model.packageName(), model.type(), Map.of(BUILDER, qualifiedName(model).member(BUILDER))));
    }

    /** How this file writes the machine's facade interface. */
    private static SpelledName facadeName(MachineAccessor accessor, Names names) {
        return names.of(accessor.machine().types().facade());
    }

    /** How this file writes the machine's generated companion. */
    private static SpelledName companionName(MachineAccessor accessor, Names names) {
        return names.of(MachineGenerator.qualifiedName(accessor.machine()));
    }

    /** How this file writes the machine's companion where it reads a static member of it. */
    private static SpelledName companionQualifier(MachineAccessor accessor, Names names) {
        return names.qualifier(MachineGenerator.qualifiedName(accessor.machine()));
    }

    /**
     * Every type the set companion writes through {@link Names}, in the order it claims them: its own first, then
     * {@code GraphDefinition} when a machine binds another one, then the fixed ones, then the machines', then, where
     * an accessor lambda catches what an accessor throws, {@code Throwable} and the types the lambdas catch.
     */
    private static Map<TypeName, PackageName> types(SetModel model, BoundInvocation invocations) {
        Map<TypeName, PackageName> types = new LinkedHashMap<>();
        Names.claim(types, model.type());
        Names.claim(types, qualifiedName(model));
        if (!children(model).isEmpty()) {
            Names.claim(types, CompanionTypes.GRAPH_DEFINITION);
        }
        if (model.hasAsync()) {
            for (TypeName fixed : List.of(SharedTypeNames.MACHINE, CompanionTypes.DURATION, CompanionTypes.CLASS,
                    CompanionTypes.ILLEGAL_ARGUMENT)) {
                Names.claim(types, fixed);
            }
        }
        for (TypeName fixed : List.of(CompanionTypes.MACHINE_OBSERVER, CompanionTypes.MACHINE_REGISTRY,
                CompanionTypes.STATE_MACHINES, CompanionTypes.OBJECTS, CompanionTypes.EXECUTOR,
                CompanionTypes.INSTANT_SOURCE, SharedTypeNames.GENERATED_COMPANION, SharedTypeNames.SUPPRESS_WARNINGS,
                CompanionTypes.OVERRIDE, CompanionTypes.ILLEGAL_STATE)) {
            Names.claim(types, fixed);
        }
        for (MachineAccessor accessor : model.machines()) {
            MachineModel machine = accessor.machine();
            Names.claim(types, machine.types().facade());
            Names.claim(types, MachineGenerator.qualifiedName(machine));
            MachineGenerator.claimMachineTypes(types, machine.types());
        }
        for (TypeElement dependency : model.dependencies()) {
            Names.claim(types, dependency);
        }
        MachineGenerator.claimCaught(types, caught(model, invocations));
        return types;
    }
}
