package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.FlowKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.test.CheckedProperty;
import io.github.graphmaquina.test.FixedProperty;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.OutcomeAssert;
import io.github.graphmaquina.test.ViewContext;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The context and the property of a failed assertion as types: the text each prints, and what tells two apart. */
class ErrorFieldsTest {

    /** Every fixed property with the label its failures print, written out so that a renamed constant changes no message. */
    private static final String LABELS = """
            ABORTED_AUTOMATIC_STEP=aborted automatic step
            ABORTED_REACTION=aborted reaction
            ACTION=action
            ACTIONS=actions
            APPLIED=applied
            APPLIED_SIZE=applied size
            ASYNC=async
            ASYNC_ACTION=async action
            AT=at
            AUTOMATIC=automatic
            AUTOMATIC_ABORT=automatic abort
            AUTOMATIC_BLOCK=automatic block
            AUTOMATIC_FAILURE=automatic failure
            AUTOMATIC_TRANSITIONS=automatic transitions
            AUTOMATIC_CHAIN=automaticChain
            CALL=call
            CASCADE_PATH=cascade path
            CAUSE=cause
            CHANGES=changes
            CHILD=child
            CHILD_STARTS=child starts
            CHOSEN=chosen
            CODE=code
            CODES=codes
            COMPLETION=completion
            CONTENT=content
            COUNT=count
            CYCLES=cycles
            DEFAULT_REASON=default reason
            DEPTH=depth
            DETAIL=detail
            ENTITY=entity
            ENTITY_AUTOMATIC_STEPS=entity automatic steps
            ENTITY_REACTIONS=entity reactions
            ENTITY_RECORDS=entity records
            ENTITY_STATE=entity state
            ENTRY=entry
            ENTRY_TYPES=entry types
            ERROR_COUNT=error count
            EXITS=exits
            EXPLANATION=explanation
            EXTERNAL=external
            FAILED_ENTITY=failed entity
            FAILS_ON=failsOn
            FAILURE=failure
            FAILURE_KIND=failure kind
            FAILURE_ROUTE_CONTINUES=failure route continues
            FAILURE_TRANSITION=failure transition
            FROM=from
            GATE=gate
            GUARD=guard
            GUARDS=guards
            HOOK=hook
            HOPS=hops
            INITIAL=initial
            INPUT=input
            INPUT_IDENTITY=input identity
            INPUT_TYPE=input type
            INVOCATION=invocation
            KEY=key
            KEYS=keys
            KIND=kind
            LAST_ENTRY=last entry
            MOVED_TO=moved to
            NAMES=names
            NODE=node
            NODES=nodes
            OUTCOME=outcome
            PARENT=parent
            PARENT_KEY=parent key
            PATH=path
            PEER=peer
            PENDING=pending
            PENDING_SIZE=pending size
            PHASE=phase
            PREVIOUS=previous
            PROBLEM_COUNT=problem count
            REACHABLE=reachable
            REASON=reason
            RECORDED_STATE=recorded state
            RECOVERY_CONTINUES=recovery continues
            RECOVERY_RULE=recovery rule
            RECOVERY_RULES=recovery rules
            REJECTIONS=rejections
            REQUESTED_TRANSITION=requested transition
            RULES=rules
            SHORTEST_PATH=shortest path
            SIZE=size
            STATE=state
            STATES_WRITTEN=states written
            STATUS=status
            STATUSES=statuses
            SUBMACHINE=submachine
            SUCCESSORS=successors
            SYNC_ACTION=sync action
            TARGET=target
            TERMINALS=terminals
            TIMEOUT=timeout
            TO=to
            TRANSITION=transition
            TRANSITIONS=transitions
            TYPE=type
            VARIANT=variant
            WATCH=watch
            """;

    @Test
    void everyFixedPropertyPrintsItsLabel() {
        assertEquals(LABELS, Arrays.stream(FixedProperty.values())
                .map((FixedProperty property) -> property.name() + "=" + property + "\n")
                .collect(Collectors.joining()));
        for (FixedProperty property : FixedProperty.values()) {
            assertEquals(property.toString(), property.label());
        }
    }

    @Test
    void aPropertyThatNamesAValuePrintsItInItsLabel() {
        FlowKey<String> key = FlowKey.of("batch", String.class);
        assertPrints("index 3 present", new CheckedProperty.IndexPresent(3));
        assertPrints("path[2]", new CheckedProperty.PathStep(2));
        assertPrints("value of " + key, new CheckedProperty.FlowValue(key));
        assertPrints("exit DONE", new CheckedProperty.Exit(State.DONE));
        assertPrints(Reported.RECOVERY_CONTINUES_FOR + Declined.class.getName(),
                new CheckedProperty.RecoveryContinues(Declined.class));
        assertPrints("scripted response for call 4", new CheckedProperty.ScriptedResponse(4));
        assertNotEquals(new CheckedProperty.IndexPresent(1), new CheckedProperty.IndexPresent(2));
    }

    @Test
    void aFailureAnswersTheTypedPropertyAndContext() {
        Outcome<String, State, Id> outcome = new Outcome.Applied<>("a", State.NEW, Id.PREPARE, State.READY,
                List.of(), List.of());
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> OutcomeAssert.assertThat(outcome).isApplied().movedTo(State.DONE));
        assertEquals(FixedProperty.MOVED_TO, error.property());
        assertNotEquals(FixedProperty.TARGET, error.property());
        assertEquals(new ViewContext(Context.APPLIED_OUTCOME.text()), error.context());
        assertNotEquals(new ViewContext(Context.OUTCOME.text()), error.context());
    }

    /** A helper names a property of its own by its label, whatever the type prints, and gives the view any name. */
    @Test
    void aHelperRaisesTheErrorWithAPropertyOfItsOwn() {
        GraphAssertionError error = new GraphAssertionError(new ViewContext("price list"), PriceProperty.TOTAL, 10, 12);
        assertEquals("price list: total price expected <10> but was <12>", error.getMessage());
        assertEquals(PriceProperty.TOTAL, error.property());
    }

    @Test
    void aFailureNeedsAContextAndAProperty() {
        assertEquals(ArgumentError.NULL_CONTEXT.message(), assertThrows(NullPointerException.class,
                () -> new GraphAssertionError(null, FixedProperty.SIZE, 1, 2)).getMessage());
        assertEquals(ArgumentError.NULL_PROPERTY.message(), assertThrows(NullPointerException.class,
                () -> new GraphAssertionError(new ViewContext("list"), null, 1, 2)).getMessage());
        assertThrows(NullPointerException.class, () -> new ViewContext(null));
    }

    private static void assertPrints(String label, CheckedProperty property) {
        assertEquals(label, property.label());
        assertEquals(label, property.toString());
    }

    private enum PriceProperty implements CheckedProperty {

        TOTAL;

        @Override
        public String label() {
            return "total price";
        }
    }

    private static final class Declined implements FailureKind { }
}
