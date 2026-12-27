package consumer;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.test.fixtures.TestDomain;

/**
 * Where a failed assertion says it happened, as the tests expect it. The words are what a user reads, so they are
 * written out here and never taken from the library; what follows them is a {@link Part}, or a text only one
 * test needs.
 */
record Context(String text) {

    static final Context ABORT = new Context("abort");
    static final Context ACTION_OUTCOME = new Context("action outcome");
    static final Context AFTER_COMMIT_FAILURE = new Context("after-commit failure");
    static final Context APPLIED_OUTCOME = new Context("applied outcome");
    static final Context ASYNC_TEST = new Context("async test");
    static final Context AUTOMATIC_STEPS = new Context("automatic steps");
    static final Context CALL_FAILURE = new Context("call failure");
    static final Context CASCADE_ABORT = new Context("cascade abort");
    static final Context CHOICE_ELIGIBILITY = new Context("choice eligibility");
    static final Context COMMIT_FAILURE = new Context("commit failure");
    static final Context CONTROLLED_ASYNC_ACTION = new Context("controlled async action");
    static final Context CONTROLLED_ASYNC_GUARD = new Context("controlled async guard");
    static final Context ELIGIBILITY = new Context("eligibility");
    static final Context ENTITY = new Context("entity");
    static final Context FAILED_OUTCOME = new Context("failed outcome");
    static final Context FAILURE = new Context("failure");
    static final Context FLOW = new Context("flow");
    static final Context GRAPH = new Context("graph");
    static final Context GRAPH_TOPOLOGY = new Context("graph topology");
    static final Context GUARD_RESULT = new Context("guard result");
    static final Context IGNORED_OUTCOME = new Context("ignored outcome");
    static final Context INVALID_GRAPH = new Context("invalid graph");
    static final Context JOURNAL = new Context("journal");
    static final Context OPERATION = new Context("operation");
    static final Context OUTCOME = new Context("outcome");
    static final Context OUTCOME_FLOW = new Context("outcome.flow");
    static final Context REACTIONS = new Context("reactions");
    static final Context RECORDED_TRANSITIONS = new Context("recorded transitions");
    static final Context REJECTED_OUTCOME = new Context("rejected outcome");
    static final Context STARTS = new Context("starts");
    static final Context TRAIL = new Context("trail");
    static final Context TRANSITION_RECORDS = new Context("transition records");

    /** The graph of {@link TestDomain}, or any other over the same entity and states. */
    static final Context TEST_DOMAIN = graph(TestDomain.Entity.class, TestDomain.State.class);

    /** The graph of the machine over these two types. */
    static Context graph(Class<?> entity, Class<? extends Enum<?>> states) {
        return new Context(entity.getName() + "/" + states.getName());
    }

    /** The part of this context that belongs to one machine. */
    Context forKey(MachineKey<?, ?, ?> key) {
        return then(" for " + key);
    }

    /** This context, about one of its parts. */
    Context then(Part part) {
        return then(part.text());
    }

    /** This context followed by {@code suffix}. */
    Context then(String suffix) {
        return new Context(text + suffix);
    }

    @Override
    public String toString() { return text; }
}
