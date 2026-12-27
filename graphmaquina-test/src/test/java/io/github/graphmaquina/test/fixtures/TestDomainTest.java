package io.github.graphmaquina.test.fixtures;

import static io.github.graphmaquina.test.fixtures.CallbackNames.AUDIT_HOOK;
import static io.github.graphmaquina.test.fixtures.CallbackNames.FIRST_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PREPARE_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.SECOND_GUARD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionRef;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardRef;
import io.github.graphmaquina.api.HookRef;
import io.github.graphmaquina.api.TransitionKey;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Contract of the shared fixture. This class builds {@link TestDomain}'s graph and registry and pins the
 * shape the other tests read off it: which edges exist, in the order a definition lists them although the
 * fixture declares them in neither that order nor its reverse, and which identifiers have none, the full
 * description of the async edge, the rejection policy of every state, the initial state, the terminals, and
 * that a registry can actually be built from an asynchronous and from a purely synchronous graph.
 */
class TestDomainTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);

    /**
     * The declared edges, in the canonical order the definition keeps them: by origin, then identifier, then
     * destination. The fixture declares them in neither that order nor its reverse.
     */
    private static final List<Map.Entry<TransitionKey<State, Id>, State>> EXPECTED_EDGES = List.of(
            Map.entry(new TransitionKey<>(State.NEW, Id.PREPARE), State.READY),
            Map.entry(new TransitionKey<>(State.NEW, Id.RECOVER), State.FAILED),
            Map.entry(new TransitionKey<>(State.READY, Id.FINISH), State.DONE));

    @Test
    void onlyTheDeclaredEdgesExistAndTheyKeepTheirCanonicalOrder() {
        GraphDefinition<Entity, State, Id> graph = TestDomain.graph(TIMEOUT);
        List<Map.Entry<TransitionKey<State, Id>, State>> edges = new ArrayList<>();
        for (TransitionSpec<Entity, State, Id> spec : graph.transitions()) {
            edges.add(Map.entry(spec.key(), spec.to()));
        }
        assertEquals(EXPECTED_EDGES, edges);
        assertEquals(Optional.empty(), graph.findTransition(State.NEW, Id.ABANDON));
        assertEquals(Optional.empty(), graph.findTransition(State.READY, Id.PREPARE));
        assertEquals(new TransitionKey<>(State.NEW, Id.PREPARE),
                graph.findTransition(State.NEW, Id.PREPARE).orElseThrow().key());
    }

    @Test
    void theActionEdgeCarriesItsWholeShape() {
        TransitionSpec<Entity, State, Id> edge =
                TestDomain.graph(TIMEOUT).findTransition(State.NEW, Id.PREPARE).orElseThrow();
        assertEquals(TransitionKind.ACTION, edge.kind());
        assertEquals(State.READY, edge.to());
        assertEquals(Optional.of(PREPARE_ACTION), edge.action().map(ActionRef::name));
        assertTrue(edge.action().orElseThrow().isAsync(), "the prepare action must be asynchronous");
        List<GuardName> guards = edge.guards().stream().map(GuardRef::name).toList();
        assertEquals(List.of(FIRST_GUARD, SECOND_GUARD), guards);
        assertEquals(Optional.of(TIMEOUT), edge.timeout());
        assertEquals(Optional.of(Id.RECOVER), edge.onFailure());
        assertEquals(List.of(IOException.class), edge.failsOn());
        assertEquals(Optional.of(AUDIT_HOOK), edge.afterCommit().map(HookRef::name));
    }

    @Test
    void everyStateCarriesTheRejectionPolicyItDeclaredOrTheGeneratedTerminalOne() {
        GraphDefinition<Entity, State, Id> graph = TestDomain.graph(TIMEOUT);
        assertEquals(Policy.PREPARE_FIRST.text(), graph.policy(State.NEW).otherwise().text());
        assertEquals(Policy.FINISH_ONLY.text(), graph.policy(State.READY).otherwise().text());
        assertEquals(Policy.DONE_IS_TERMINAL.text(), graph.policy(State.DONE).otherwise().text());
        assertEquals(Policy.FAILED_IS_TERMINAL.text(), graph.policy(State.FAILED).otherwise().text());
        assertEquals(Policy.PREPARE_FIRST.text(), graph.policy(State.NEW).reasonFor(Id.ABANDON).text());
    }

    @Test
    void theGraphDeclaresItsInitialStateTerminalsAndAsyncEdges() {
        GraphDefinition<Entity, State, Id> graph = TestDomain.graph(TIMEOUT);
        assertEquals(State.NEW, graph.initial());
        assertEquals(Set.of(State.DONE, State.FAILED), graph.terminals());
        assertTrue(graph.hasAsync(), "the fixture must expose an asynchronous edge");
    }

    @Test
    void theFixtureBuildsARegistryForItsAsynchronousGraph() {
        GraphDefinition<Entity, State, Id> graph = TestDomain.graph(TIMEOUT);
        try (MachineRegistry registry = TestDomain.registry(graph)) {
            assertNotNull(registry.of(TestDomain.KEY));
        }
    }

    @Test
    void theFixtureBuildsARegistryForAGraphWithoutAsynchronousEdges() {
        GraphDefinition<Entity, State, Id> graph = graphWithoutAsyncEdges();
        assertFalse(graph.hasAsync(), "this graph must have no asynchronous edge");
        try (MachineRegistry registry = TestDomain.registry(graph)) {
            assertNotNull(registry.of(TestDomain.KEY));
        }
    }

    private static GraphDefinition<Entity, State, Id> graphWithoutAsyncEdges() {
        return StateGraph.define(TestDomain.KEY).initial(State.NEW)
                .terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, Policy.PREPARE_FIRST.text())
                .statePolicy(State.READY, Policy.FINISH_ONLY.text())
                .transition(Id.PREPARE, State.NEW, State.READY).endTransition()
                .transition(Id.RECOVER, State.NEW, State.FAILED).endTransition()
                .transition(Id.FINISH, State.READY, State.DONE).endTransition()
                .build();
    }
}
