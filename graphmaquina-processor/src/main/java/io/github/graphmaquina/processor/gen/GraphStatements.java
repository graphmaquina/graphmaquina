package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.annotation.internal.CompanionMethod;
import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.internal.Messages;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.AutomaticOrderModel;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.Property;
import io.github.graphmaquina.processor.model.RecoveryModel;
import io.github.graphmaquina.processor.model.RejectionModel;
import io.github.graphmaquina.processor.model.RuleModel;
import io.github.graphmaquina.processor.model.StatePolicyModel;
import io.github.graphmaquina.processor.model.SubmachineModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import io.github.graphmaquina.processor.model.WatchModel;
import io.github.graphmaquina.processor.model.WatchOwner;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;

/**
 * Writes the {@code graph(...)} and the {@code structure()} of a machine's companion and, for a graph of more than
 * {@value MachineGenerator#DECLARATIONS_PER_METHOD} declarations, the private methods {@code graphPart1},
 * {@code graphPart2}, … and {@code structurePart1}, {@code structurePart2}, … that make those declarations in place of
 * each, as {@link MachineGenerator} describes them.
 *
 * <p>{@code structure()} makes the very declarations {@code graph(...)} makes, but takes nothing: it reads the
 * definition of each child from that child's own {@code structure()}, and calls each instance member of a class with
 * instance members on the receiver {@code UnboundCollaborator.<Host>of(host, companion)} returns, which throws when
 * the callable runs. Every other expression, a call of a static member, a property read and a built-in watch
 * condition, is the one {@code graph(...)} writes.</p>
 */
final class GraphStatements {

    private GraphStatements() { }

    /** Writes {@code graph(...)}, and after it the private methods that declare part of the graph, if any. */
    static void graph(MachineModel model, Names names, MachineVariables variables, BoundInvocation invocations,
                      SourceWriter out) {
        SpelledName objects = names.qualifier(CompanionTypes.OBJECTS);
        List<String> declarations = new ArrayList<>();
        List<VariableName> declared = new ArrayList<>();
        List<String> tags = new ArrayList<>();
        for (MachineTypes child : model.children()) {
            VariableName name = variables.definitions().get(ElementNames.type(child.facade()));
            declarations.add(MachineGenerator.renderDefinitionType(child, names) + " " + name);
            declared.add(name);
            tags.add("@param " + name + " the definition of {@code " + child.facade().getQualifiedName()
                    + "}, which the graph binds as a sub-machine");
        }
        for (TypeElement dependency : model.instanceDependencies()) {
            VariableName name = variables.parameters().get(ElementNames.type(dependency));
            declarations.add(names.of(dependency) + " " + name);
            declared.add(name);
            tags.add("@param " + name + " the {@code " + dependency.getQualifiedName()
                    + "} whose instance members the graph calls");
        }
        tags.add("@return the definition");
        String builderSource = names.of(CompanionTypes.GRAPH_BUILDER)
                + MachineGenerator.renderTypeArguments(model.types(), names);
        List<List<String>> statements = statements(model, names, variables, invocations);
        out.javadoc("The definition, built from the annotations of {@link "
                + names.of(model.types().facade()) + "}. "
                + (model.children().isEmpty() ? "One parameter"
                        : "One parameter per machine it binds as a sub-machine, which takes its definition, then one")
                + " per class with instance members.", tags);
        out.open("public static " + MachineGenerator.renderDefinitionType(model.types(), names) + " "
                + CompanionMethod.GRAPH + "("
                + String.join(", ", declarations) + ")");
        for (VariableName name : declared) {
            out.line(objects + ".requireNonNull(" + name + ", \"" + name + "\");");
        }
        out.line(builderSource + " " + variables.builder() + " = " + names.qualifier(CompanionTypes.STATE_GRAPH)
                + ".define(" + MachineGenerator.KEY + ");");
        declareAndBuild(statements, declared, variables, out);
        partMethods(statements, declarations, builderSource, CompanionMethod.GRAPH + "(...)", variables, out);
    }

    /**
     * Writes {@code structure()}, which declares the graph {@code graph(...)} declares with no collaborator bound, and
     * after it the private methods that declare part of that graph, if any. It reads the definition of each child
     * once, from that child's {@code structure()}, into a variable named as the parameter of {@code graph(...)} that
     * takes it, and hands it to those methods as {@code graph(...)} hands its parameter.
     */
    static void structure(MachineModel model, Names names, MachineVariables variables, BoundInvocation invocations,
                          SourceWriter out) {
        TypeName companion = MachineGenerator.qualifiedName(model);
        CompanionMethod structure = CompanionMethod.STRUCTURE;
        List<String> declarations = new ArrayList<>();
        List<VariableName> declared = new ArrayList<>();
        List<String> children = new ArrayList<>();
        for (MachineTypes child : model.children()) {
            VariableName name = variables.definitions().get(ElementNames.type(child.facade()));
            String declaration = MachineGenerator.renderDefinitionType(child, names) + " " + name;
            declarations.add(declaration);
            declared.add(name);
            children.add(declaration + " = " + names.qualifier(ElementNames.companionOf(child.facade())) + "."
                    + structure + "();");
        }
        Map<TypeName, String> receiverExpressions = new LinkedHashMap<>();
        for (TypeElement dependency : model.instanceDependencies()) {
            TypeName host = ElementNames.type(dependency);
            receiverExpressions.put(host, names.qualifier(CompanionTypes.UNBOUND_COLLABORATOR) + ".<"
                    + names.of(host) + ">of("
                    + MachineGenerator.quote(host.value()) + ", " + MachineGenerator.quote(companion.value()) + ")");
        }
        MachineVariables unbound = variables.unbound(receiverExpressions);
        String builderSource = names.of(CompanionTypes.GRAPH_BUILDER)
                + MachineGenerator.renderTypeArguments(model.types(), names);
        List<List<String>> statements = statements(model, names, unbound, invocations);
        out.blank();
        out.javadoc("The definition as the annotations of {@link "
                + names.of(model.types().facade()) + "} declare it, with no"
                + " collaborator bound, for inspection, structural tests and diagrams."
                + (model.children().isEmpty() ? "" : " Each machine it binds as a sub-machine is read from the {@code "
                        + structure + "()} of that machine's companion.")
                + " An action, guard, hook or lookup that calls an instance member of a class throws"
                + " {@code IllegalStateException} when it runs; a static member, a property read and a built-in watch"
                + " condition run as in {@code graph(...)}. Build machines from {@code graph(...)}.",
                List.of("@return the definition, with no collaborator bound"));
        out.open("public static " + MachineGenerator.renderDefinitionType(model.types(), names) + " " + structure
                + "()");
        for (String child : children) {
            out.line(child);
        }
        out.line(builderSource + " " + unbound.builder() + " = " + names.qualifier(CompanionTypes.STATE_GRAPH)
                + ".define(" + MachineGenerator.KEY + ");");
        declareAndBuild(statements, declared, unbound, out);
        partMethods(statements, declarations, builderSource, structure + "()", unbound, out);
    }

    /**
     * Writes the rest of {@code graph(...)}: its {@code statements}, or, for a graph too large for one method, a
     * call of each private method that makes part of them, which takes the builder and the parameters
     * {@code declared}, then the statement that builds the definition.
     */
    private static void declareAndBuild(List<List<String>> statements, List<VariableName> declared,
                                        MachineVariables variables, SourceWriter out) {
        VariableName graph = variables.builder();
        int parts = parts(statements.size());
        if (parts == 0) {
            declare(statements, graph, out);
        }
        String arguments = declared.isEmpty() ? "" : ", " + VariableNames.joinNames(declared);
        for (int part = 1; part <= parts; part++) {
            out.line(graph + " = " + variables.part().orElseThrow() + part + "(" + graph + arguments + ");");
        }
        out.line("return " + graph + ".build();");
        out.close();
    }

    /**
     * Writes the private methods that make {@code statements} for a graph too large for the method that
     * {@code methodText} names, the {@code graph(...)} or the {@code structure()} that calls them, each taking the
     * builder, typed {@code builderSource}, then the parameters {@code declarations} of that method, and returning the
     * builder; none for a graph that method declares itself.
     */
    private static void partMethods(List<List<String>> statements, List<String> declarations,
                                    String builderSource, String methodText, MachineVariables variables,
                                    SourceWriter out) {
        VariableName graph = variables.builder();
        int parts = parts(statements.size());
        String parameterList = declarations.isEmpty() ? "" : ", " + String.join(", ", declarations);
        for (int part = 1; part <= parts; part++) {
            int first = (part - 1) * MachineGenerator.DECLARATIONS_PER_METHOD;
            int last = Math.min(statements.size(), first + MachineGenerator.DECLARATIONS_PER_METHOD);
            out.blank();
            out.line("/** Declarations " + (first + 1) + " to " + last + " of the definition {@code " + methodText
                    + "} builds, in its order. */");
            out.open("private static " + builderSource + " " + variables.part().orElseThrow() + part + "("
                    + builderSource + " " + graph + parameterList + ")");
            declare(statements.subList(first, last), graph, out);
            out.line("return " + graph + ";");
            out.close();
        }
    }

    /**
     * Writes each of {@code statements} as one statement that hands the builder {@code graph} holds to that
     * declaration's chain and keeps the builder the chain returns, so no chain is longer than one declaration's.
     */
    private static void declare(List<List<String>> statements, VariableName graph, SourceWriter out) {
        for (List<String> statement : statements) {
            for (int line = 0; line < statement.size(); line++) {
                String text = (line == 0 ? graph + " = " + graph : "") + statement.get(line)
                        + (line == statement.size() - 1 ? ";" : "");
                if (line == 1) {
                    out.indent().indent();
                }
                out.line(text);
            }
            if (statement.size() > 1) {
                out.outdent().outdent();
            }
        }
    }

    /**
     * The number of private methods that declare the graph of {@code declarations} declarations: none when
     * {@code graph(...)} makes them itself, which it does up to {@link MachineGenerator#DECLARATIONS_PER_METHOD}.
     */
    static int parts(int declarations) {
        return declarations <= MachineGenerator.DECLARATIONS_PER_METHOD
                ? 0 : (declarations + MachineGenerator.DECLARATIONS_PER_METHOD - 1)
                        / MachineGenerator.DECLARATIONS_PER_METHOD;
    }

    /**
     * The declarations the companion makes on the graph's builder, in the order the DSL takes them: the initial state,
     * the chain when it is not the default, the terminals, the cycle allowances, the policies, the rejections, each
     * edge from each of its origins, the automatic orders, the watches and the sub-machines. Each declaration is the
     * lines of its chain, the first starting with the call that opens it and every other with a call it makes on what
     * the previous one returned.
     */
    private static List<List<String>> statements(MachineModel model, Names names, MachineVariables variables,
                                                 BoundInvocation invocations) {
        MachineTypes types = model.types();
        List<List<String>> statements = new ArrayList<>();
        statements.add(List.of(".initial(" + names.constantExpression(types, model.initial()) + ")"));
        if (declaresChain(model)) {
            statements.add(List.of(".automaticChain(" + names.of(SharedTypeNames.AUTOMATIC_CHAIN) + "."
                    + model.automaticChain().name() + ")"));
        }
        for (StateName terminal : model.terminals()) {
            statements.add(List.of(".terminal(" + names.constantExpression(types, terminal) + ")"));
        }
        for (StateName state : model.cycleAllowed()) {
            statements.add(List.of(".allowsCycle(" + names.constantExpression(types, state) + ")"));
        }
        for (StatePolicyModel policy : model.policies()) {
            statements.add(List.of(".statePolicy(" + names.constantExpression(types, policy.state()) + ", "
                    + MachineGenerator.quote(policy.otherwise()) + ")"));
        }
        for (RejectionModel rejection : model.rejections()) {
            statements.add(List.of(".reject(" + names.constantExpression(types, rejection.from()) + ", "
                    + names.constantExpression(types, rejection.transition()) + ", "
                    + MachineGenerator.quote(rejection.reason()) + ")"));
        }
        for (TransitionModel transition : model.allTransitions()) {
            for (StateName from : transition.from()) {
                statements.add(List.of(transition(model, names, variables, invocations, transition, from)));
            }
        }
        for (AutomaticOrderModel order : model.automaticOrders()) {
            statements.add(List.of(".automaticOrder(" + names.constantExpression(types, order.from()) + ", "
                    + identifiersExpression(names, types, order.transitions()) + ")"));
        }
        for (WatchModel watch : model.watches()) {
            statements.add(watch(model, names, variables, invocations, watch));
        }
        for (SubmachineModel submachine : model.submachines()) {
            statements.add(submachine(model, names, variables, invocations, submachine));
        }
        return statements;
    }

    /** Whether the graph declares its chain: only an {@code ON_ADVANCE} one, since the default is the builder's. */
    static boolean declaresChain(MachineModel model) {
        return model.automaticChain() != AutomaticChain.AFTER_COMMIT;
    }

    /** How many declarations {@link #statements} makes for {@code model}, counted before any of them is written. */
    static int declarations(MachineModel model) {
        int declarations = 1 + (declaresChain(model) ? 1 : 0) + model.terminals().size()
                + model.cycleAllowed().size() + model.policies().size() + model.rejections().size()
                + model.automaticOrders().size() + model.watches().size() + model.submachines().size();
        for (TransitionModel transition : model.allTransitions()) {
            declarations += transition.from().size();
        }
        return declarations;
    }

    /** The chain of one edge from {@code from}, from the call that opens it to the one that closes it. */
    private static String transition(MachineModel model, Names names, MachineVariables variables,
                                     BoundInvocation invocations, TransitionModel transition, StateName from) {
        MachineTypes types = model.types();
        List<VariableName> context = List.of(VariableNames.unique("context", variables.taken()));
        List<VariableName> entity = List.of(variables.entity());
        StringBuilder line = new StringBuilder(".transition("
                + names.constantExpression(types, transition.transitionId()) + ", "
                + names.constantExpression(types, from) + ", "
                + names.constantExpression(types, transition.to()) + ")");
        if (transition.automatic()) {
            line.append(".automatic()");
        }
        if (transition.gate()) {
            line.append(".gate()");
        }
        if (transition.external()) {
            line.append(".external()");
        }
        if (transition.kind() == TransitionKind.ACTION) {
            Binding action = transition.action().orElseThrow();
            line.append(action.async() ? ".asyncAction(" : ".action(")
                    .append(MachineGenerator.quote(transition.name().orElseThrow().value()))
                    .append(", ").append(lambda(action, context, true, variables, names, invocations)).append(')');
            transition.timeout().ifPresent((Duration timeout) -> line.append(".timeout(")
                    .append(names.qualifier(CompanionTypes.DURATION)).append(".parse(\"").append(timeout)
                    .append("\"))"));
        }
        for (Binding guard : transition.guards()) {
            line.append(guard.async() ? ".asyncGuard(" : ".guard(")
                    .append(MachineGenerator.quote(guard.methodName().value()))
                    .append(", ").append(lambda(guard, context, true, variables, names, invocations))
                    .append(propagatedTypes(names, guard.propagates())).append(')');
        }
        failureRoutes(line, names, types, transition);
        transition.afterCommit().ifPresent((Binding hook) -> {
            boolean contextual = hook.arguments().size() == 2;
            line.append(contextual ? ".afterCommitWith(" : ".afterCommit(")
                    .append(MachineGenerator.quote(hook.methodName().value())).append(", ")
                    .append(lambda(hook, contextual ? hookParameters(entity.get(0), variables) : entity, false,
                            variables, names, invocations))
                    .append(')');
        });
        return line.append(".endTransition()").toString();
    }

    /**
     * The calls that name the routes a failure of {@code transition} takes: its {@code onFailure}, which continues the
     * chain of automatic attempts when the edge says so, its {@code failsOn} types and its recovery rules, each of
     * which continues the chain when it says so.
     */
    private static void failureRoutes(StringBuilder line, Names names, MachineTypes types,
                                      TransitionModel transition) {
        transition.onFailure().ifPresent((TransitionName recovery) -> line
                .append(transition.onFailureContinues() ? ".onFailureAndContinue(" : ".onFailure(")
                .append(names.constantExpression(types, recovery)).append(')'));
        for (TypeMirror type : transition.failsOn()) {
            line.append(".failsOn(").append(TypeSource.render(type)).append(".class)");
        }
        for (RecoveryModel recovery : transition.recoveries()) {
            line.append(recovery.continueChain() ? ".recoverAndContinue(" : ".recover(")
                    .append(TypeSource.render(recovery.kind())).append(".class, ")
                    .append(names.constantExpression(types, recovery.transition()))
                    .append(recoveryTypes(names, recovery.failsOn())).append(')');
        }
    }

    /**
     * {@code List.of(A, B)} over the identifiers {@code ids} of the machine {@code types}, in their order, with
     * {@code List} written as the file writes the type it claimed.
     */
    static String identifiersExpression(Names names, MachineTypes types, List<TransitionName> ids) {
        List<String> constants = new ArrayList<>();
        for (TransitionName id : ids) {
            constants.add(names.constantExpression(types, id));
        }
        return names.qualifier(CompanionTypes.LIST) + ".of(" + String.join(", ", constants) + ")";
    }

    /**
     * What follows the lambda in the {@code guard} or {@code asyncGuard} call of a guard that propagates {@code types}:
     * nothing for none, {@code , List.of(A.class, B.class)} otherwise, in the order the guard declares them.
     */
    private static String propagatedTypes(Names names, List<TypeMirror> types) {
        if (types.isEmpty()) {
            return "";
        }
        List<String> classes = new ArrayList<>();
        for (TypeMirror type : types) {
            classes.add(TypeSource.render(type) + ".class");
        }
        return ", " + names.qualifier(CompanionTypes.LIST) + ".of(" + String.join(", ", classes) + ")";
    }

    /**
     * What follows the identifier in the {@code recover} call of a rule that lists {@code types}: nothing for none,
     * {@code , A.class} for one, and {@code , List.of(A.class, B.class)} for more, in the order the rule lists them.
     */
    private static String recoveryTypes(Names names, List<TypeMirror> types) {
        if (types.isEmpty()) {
            return "";
        }
        List<String> classes = new ArrayList<>();
        for (TypeMirror type : types) {
            classes.add(TypeSource.render(type) + ".class");
        }
        return types.size() == 1
                ? ", " + classes.get(0)
                : ", " + names.qualifier(CompanionTypes.LIST) + ".of(" + String.join(", ", classes) + ")";
    }

    /**
     * The chain of one watch: the call that opens it, with the lambda that reads the peers of the entity and then the
     * one that finds the owner of a peer, one line per rule, and the call that closes it.
     */
    private static List<String> watch(MachineModel model, Names names, MachineVariables variables,
                                      BoundInvocation invocations, WatchModel watch) {
        SpelledName e = names.of(model.types().entityElement());
        SpelledName p = names.of(watch.peer().entityElement());
        SpelledName q = names.of(watch.peer().statesElement());
        SpelledName u = names.of(watch.peer().transitionsElement());
        MachineTypes types = model.types();
        VariableName entity = variables.entity();
        List<VariableName> arguments = conditionParameters(entity, variables);
        VariableName peer = VariableNames.unique(VariableNames.decapitalized(watch.peer().entityName()),
                variables.taken());
        String peers = propertyReader(watch.peers(), e, entity, variables, names, invocations);
        String owners = switch (watch.owner()) {
            case WatchOwner.Read read -> ownerReader(model, read, watch.state(), p, peer, variables, names,
                    invocations);
            case WatchOwner.Lookup lookup -> lookup(lookup.binding(), p, peer, variables, names, invocations);
        };
        List<String> lines = new ArrayList<>();
        lines.add(".watch(" + names.constantExpression(types, watch.state()) + ", "
                + names.qualifier(CompanionTypes.MACHINE_KEY) + ".of(" + p + ".class, " + q + ".class, " + u
                + ".class), " + peers + ", " + owners + ")");
        for (RuleModel rule : watch.rules()) {
            String condition = switch (rule.kind()) {
                case CONDITION -> MachineGenerator.quote(rule.condition().orElseThrow().methodName().value()) + ", "
                        + lambda(rule.condition().orElseThrow(), arguments, true, variables, names, invocations);
                case ALL_IN -> names.qualifier(CompanionTypes.WATCH_CONDITION) + ".allIn("
                        + names.constantExpression(watch.peer(), rule.peerState().orElseThrow()) + ")";
                case ANY_IN -> names.qualifier(CompanionTypes.WATCH_CONDITION) + ".anyIn("
                        + names.constantExpression(watch.peer(), rule.peerState().orElseThrow()) + ")";
                case NONE_IN -> names.qualifier(CompanionTypes.WATCH_CONDITION) + ".noneIn("
                        + names.constantExpression(watch.peer(), rule.peerState().orElseThrow()) + ")";
            };
            lines.add(".when(" + condition + ").execute("
                    + names.constantExpression(types, rule.transition()) + ")");
        }
        lines.add(".endWatch()");
        return lines;
    }

    /** The lambda that reads {@code property} from {@code holder}, an entity typed {@code type}. */
    private static String propertyReader(Property property, SpelledName type, VariableName holder,
                                         MachineVariables variables, Names names, BoundInvocation invocations) {
        return MachineGenerator.lambdaExpression(type + " " + holder, holder + "." + property.method() + "()",
                invocations.caught(property.accessor()).map(names::of), true, variables.rethrow());
    }

    /**
     * The lambda that reads the owner of a peer entity, typed {@code p}, through {@code read}, the owner property of
     * the watch of {@code state}. A property that returns the owner itself, rather than an {@code Optional} of it, is
     * wrapped in one after a {@code requireNonNull} whose message is the engine's for an {@code ownerOf} that returns
     * null: absence is an empty {@code Optional}, never null.
     */
    private static String ownerReader(MachineModel model, WatchOwner.Read read, StateName state, SpelledName p,
                                      VariableName peer, MachineVariables variables, Names names,
                                      BoundInvocation invocations) {
        String call = peer + "." + read.property().method() + "()";
        String refusal = Messages.describeNullOwner(EdgeTexts.describeState(
                new MachineName(model.types().entityName() + "/" + model.types().statesName()), state));
        String owner = read.optional()
                ? call
                : names.qualifier(CompanionTypes.OPTIONAL) + ".of(" + names.qualifier(CompanionTypes.OBJECTS)
                        + ".requireNonNull(" + call + ", " + MachineGenerator.quote(refusal) + "))";
        return MachineGenerator.lambdaExpression(p + " " + peer, owner,
                invocations.caught(read.property().accessor()).map(names::of), true, variables.rethrow());
    }

    /**
     * One sub-machine: the state, the child's definition and, for a child over another entity, the way to the child
     * and the way back, then its exits in declaration order.
     */
    private static List<String> submachine(MachineModel model, Names names, MachineVariables variables,
                                           BoundInvocation invocations, SubmachineModel submachine) {
        MachineTypes types = model.types();
        MachineTypes child = submachine.child();
        VariableName definition = variables.definitions().get(ElementNames.type(child.facade()));
        StringBuilder line = new StringBuilder(".submachine("
                + names.constantExpression(types, submachine.state()) + ", "
                + definition);
        if (submachine.childOf().isPresent()) {
            SpelledName e = names.of(model.types().entityElement());
            SpelledName p = names.of(child.entityElement());
            VariableName entity = variables.entity();
            VariableName peer = VariableNames.unique(VariableNames.decapitalized(child.entityName()),
                    variables.taken());
            line.append(", ").append(propertyReader(submachine.childOf().get(), e, entity, variables, names,
                    invocations));
            String back = submachine.parentOf()
                    .map((Property parentOf) -> propertyReader(parentOf, p, peer, variables, names, invocations))
                    .orElseGet(() -> lookup(submachine.parentLookup().orElseThrow(), p, peer, variables, names,
                            invocations));
            line.append(", ").append(back);
        }
        List<String> lines = new ArrayList<>();
        lines.add(line.append(')').toString());
        for (SubmachineModel.Exit exit : submachine.exits()) {
            lines.add(".exit(" + names.constantExpression(child, exit.on()) + ", "
                    + names.constantExpression(types, exit.transition()) + ")");
        }
        lines.add(".endSubmachine()");
        return lines;
    }

    /**
     * The lambda that hands an entity, typed {@code p}, to {@code binding}, an exported lookup: the
     * {@code parentLookup} of a sub-machine, which finds the parent of its child, or the {@code ownerLookup} of a
     * watch, which finds the owner of its peer. The lookup is called on the host class for a static member and on the
     * injected parameter for an instance one, and its {@code Optional} is handed to the DSL as it is.
     */
    private static String lookup(Binding binding, SpelledName p, VariableName peer, MachineVariables variables,
                                 Names names, BoundInvocation invocations) {
        return MachineGenerator.lambdaExpression(p + " " + peer,
                invocations.callExpression(binding, receiverExpression(binding, variables, names), List.of(peer)),
                invocations.caught(binding).map(names::of), true, variables.rethrow());
    }

    /**
     * The lambda that hands the arguments of the functional interface the DSL takes to the exact method the binding
     * selected: the receiver is the host class for a static member and the injected parameter for an instance one.
     * A lambda, rather than a method reference, because only a call can name the parameter types that keep the
     * selected overload when the host has another one that would also fit. {@code returns} is false for a hook, whose
     * functional interface returns nothing.
     */
    private static String lambda(Binding binding, List<VariableName> arguments, boolean returns,
                                 MachineVariables variables, Names names, BoundInvocation invocations) {
        return MachineGenerator.lambdaExpression(VariableNames.joinNames(arguments),
                invocations.callExpression(binding, receiverExpression(binding, variables, names), arguments),
                invocations.caught(binding).map(names::of), returns, variables.rethrow());
    }

    /** What the method of {@code binding} is called on: its class when it is static, else what reaches its host. */
    private static String receiverExpression(Binding binding, MachineVariables variables, Names names) {
        return binding.isStatic() ? names.qualifier(binding.owner()).value()
                : variables.receiverExpressions().get(ElementNames.type(binding.owner()));
    }

    /**
     * The three parameters of a condition lambda. They are named against one another as well as against the
     * enclosing method, because an entity type named {@code Peers} or {@code View} would otherwise give the
     * lambda two parameters of one name.
     */
    private static List<VariableName> conditionParameters(VariableName entity, MachineVariables variables) {
        Set<VariableName> taken = variables.taken();
        return List.of(VariableNames.unique(entity, taken), VariableNames.unique("peers", taken),
                VariableNames.unique("view", taken));
    }

    /**
     * Names of a contextual hook lambda's parameters, distinct from each other and from the enclosing method's,
     * because an entity type named {@code Commit} would otherwise give the lambda two parameters of one name.
     */
    private static List<VariableName> hookParameters(VariableName entity, MachineVariables variables) {
        Set<VariableName> taken = variables.taken();
        return List.of(VariableNames.unique(entity, taken), VariableNames.unique("commit", taken));
    }
}
