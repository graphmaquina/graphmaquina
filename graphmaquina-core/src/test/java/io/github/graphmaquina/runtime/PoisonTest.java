package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocParts.DISCARD_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.SUBMIT_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.Keys.ITEMS;
import static io.github.graphmaquina.fixtures.SharedReasons.OUT_OF_STOCK;
import static io.github.graphmaquina.fixtures.SharedTexts.DECLINED;
import static io.github.graphmaquina.runtime.GivenReasons.COLLECTION_UNREADABLE;
import static io.github.graphmaquina.runtime.GivenReasons.INVARIANT_BROKEN;
import static io.github.graphmaquina.runtime.GivenReasons.SHIP_FAILED;
import static io.github.graphmaquina.runtime.Role.LATE;
import static io.github.graphmaquina.runtime.ThrownNames.ABORTED_BY;
import static io.github.graphmaquina.runtime.ThrownNames.THE_POISON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.PoisonedUnitOfWorkException;
import io.github.graphmaquina.error.StateMachineException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UnknownFacadeException;
import io.github.graphmaquina.error.UnknownPeerMachineException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Facades;
import io.github.graphmaquina.fixtures.GatewayException;
import io.github.graphmaquina.fixtures.GuardProbe;
import io.github.graphmaquina.fixtures.Item;
import io.github.graphmaquina.fixtures.ItemStatus;
import io.github.graphmaquina.fixtures.ItemTransition;
import io.github.graphmaquina.fixtures.Probe;
import io.github.graphmaquina.fixtures.Sneaky;
import io.github.graphmaquina.fixtures.Thrown;
import io.github.graphmaquina.name.GuardName;
import java.io.IOException;
import java.util.AbstractCollection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * A failure inside a cascade poisons the unit of work, and a poisoned unit of work never commits: not when the
 * parent action catches the failure, not through a failure route, and not when the failure is no engine exception.
 * Refusing a cascade's arguments and reading a peer stage nothing, so neither poisons. A change to the collection
 * cascadeAll was given, made while it runs, cannot leave the root committing part of the batch.
 */
class PoisonTest {

    /** The end of a call whose action catches the refusal of PACK, an identifier of another machine. */
    private static final String FOREIGN_IDENTIFIER_REFUSED = "APPLIED, caught java.lang.IllegalArgumentException:"
            + " transition must belong to io.github.graphmaquina.fixtures.DocTransition: PACK, publish ran 0, REVIEW,"
            + " REVIEW";

    /** A collection whose elements cannot be read: copying it throws {@code failure}. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Unreadable<T> extends AbstractCollection<T> {

        private final Throwable failure;

        @Override
        public Iterator<T> iterator() {
            throw Sneaky.raise(failure);
        }

        @Override
        public int size() {
            return 1;
        }
    }

    /** What a cascade names its machine by. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Naming {
        KEY("by key"), FACADE("by facade");

        private final String label;

        @Override
        public String toString() {
            return label;
        }
    }

    /** Whether the machine that a cascade names is registered. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Target {
        KNOWN("known machine"), UNKNOWN("unknown machine");

        private final String label;

        @Override
        public String toString() {
            return label;
        }
    }

    /** A way to cascade: the method, what it names the machine by, and the policy when the method is cascadeAll. */
    private record Way(CascadeCall method, Naming naming, Optional<CascadePolicy> policy) {

        static Way single(Naming naming) {
            return new Way(CascadeCall.SINGLE, naming, Optional.empty());
        }

        static Way all(Naming naming, CascadePolicy policy) {
            return new Way(CascadeCall.ALL, naming, Optional.of(policy));
        }

        @Override
        public String toString() {
            return method + " " + naming + policy.map((CascadePolicy each) -> ", " + each).orElse("");
        }
    }

    /** A way to cascade to a machine that is registered or not. */
    private record Aimed(Way way, Target target) {

        @Override
        public String toString() {
            return way + ", " + target;
        }
    }

    final Probe<Doc, DocStatus, DocTransition> submit = new Probe<>();
    final Probe<Doc, DocStatus, DocTransition> publish = new Probe<>();
    final Probe<Doc, DocStatus, DocTransition> discard = new Probe<>();
    final GuardProbe<Doc, DocStatus, DocTransition> inStock = new GuardProbe<>();

    /**
     * SUBMIT runs the {@code submit} probe from DRAFT, and the tests make it cascade to peers in REVIEW, whose
     * PUBLISH runs {@code publish} behind the guard {@code inStock}. DISCARD is SUBMIT's failure route for a
     * GatewayException; it runs the {@code discard} action only when {@code discardRuns}.
     */
    private StateMachine<Doc, DocStatus, DocTransition> machine(boolean discardRuns) {
        TransitionBuilder<Doc, DocStatus, DocTransition> discarding = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).action(SUBMIT_ACTION, submit)
                    .failsOn(GatewayException.class).onFailure(DISCARD).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                    .action(PUBLISH_ACTION, publish).guard(new GuardName("InStock"), inStock)
                    .endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED);
        if (discardRuns) {
            discarding = discarding.action(DISCARD_ACTION, discard);
        }
        GraphDefinition<Doc, DocStatus, DocTransition> graph = discarding.endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
        return StateMachines.from(graph).state(Doc::status, Doc::setStatus).build();
    }

    /** The root swallows whatever {@code cascade} throws and returns ok, as if nothing had happened. */
    private void swallowing(AtomicReference<Throwable> caught,
                            Consumer<TransitionContext<Doc, DocStatus, DocTransition>> cascade) {
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                cascade.accept(ctx);
            } catch (Throwable thrown) {
                caught.set(thrown);
            }
            return ActionOutcome.ok();
        };
    }

    /** What the root caught and how often PUBLISH ran, as the end of a call reports them. */
    private String caughtAndRan(AtomicReference<Throwable> caught) {
        return ", caught " + caught.get() + ", publish ran " + publish.calls.size();
    }

    /** The peer's action throws an Error, which the engine never routes; the parent catches it and returns ok. */
    @Test
    void aNestedErrorPoisonsTheTransactionEvenWhenTheParentCatchesIt() {
        AssertionError broken = new AssertionError(INVARIANT_BROKEN);
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw broken;
        };
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
        Doc doc = new Doc(1, DRAFT);
        Doc peer = new Doc(2, REVIEW);
        AtomicReference<Throwable> caught = new AtomicReference<>();
        swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ctx.cascade(DOCS, peer, PUBLISH));
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(doc, SUBMIT));
        assertSame(broken, caught.get());
        assertSame(broken, error.getCause());
        assertEquals(DRAFT, doc.status());
        assertEquals(REVIEW, peer.status());
    }

    /** A checked exception from the peer's action is an abort, and an abort inside a cascade poisons. */
    @Test
    void aNestedCheckedExceptionPoisonsTheTransactionEvenWhenTheParentCatchesIt() {
        IOException shipping = new IOException(SHIP_FAILED);
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw Sneaky.raise(shipping);
        };
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
        Doc doc = new Doc(1, DRAFT);
        Doc peer = new Doc(2, REVIEW);
        AtomicReference<Throwable> caught = new AtomicReference<>();
        swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ctx.cascade(DOCS, peer, PUBLISH));
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(doc, SUBMIT));
        assertSame(caught.get(), error);
        assertSame(shipping, error.getCause());
        assertEquals(DRAFT, doc.status());
        assertEquals(REVIEW, peer.status());
    }

    /** Whatever the policy, an Error in one element poisons, and none of the elements that ran before it commits. */
    @Test
    void aNestedErrorInsideCascadeAllPoisonsTheTransaction() {
        AssertionError broken = new AssertionError(INVARIANT_BROKEN);
        List<String> ends = new ArrayList<>();
        for (CascadePolicy policy : CascadePolicy.values()) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
            Doc doc = new Doc(1, DRAFT);
            Doc failing = new Doc(13, REVIEW);
            List<Doc> peers = List.of(new Doc(11, REVIEW), new Doc(12, REVIEW), failing);
            publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                if (ctx.entity() == failing) {
                    throw broken;
                }
                return ActionOutcome.ok();
            };
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    ctx.cascadeAll(DOCS, peers, PUBLISH, policy));
            String end = endOfTheCallAbortedByTheError(machine, doc, broken);
            ends.add(cascadeEnd(policy, end, named(caught.get(), broken), doc, peers));
        }
        assertEquals(List.of(
                "FAIL_FAST: aborted by the Error, parent caught the Error, DRAFT, [REVIEW, REVIEW, REVIEW]",
                "COLLECT: aborted by the Error, parent caught the Error, DRAFT, [REVIEW, REVIEW, REVIEW]"), ends);
    }

    /** How {@code thrown} is written: as the Error when it is {@code broken}. */
    private static String named(Throwable thrown, AssertionError broken) {
        return thrown == broken ? "the Error" : String.valueOf(thrown);
    }

    /** The end of the call of {@code doc} that cascaded to {@code peers}, what its action caught and their states. */
    private static String cascadeEnd(CascadePolicy policy, String end, String caught, Doc doc, List<Doc> peers) {
        return policy + ": " + end + ", parent caught " + caught + ", " + doc.status() + ", "
                + peers.stream().map(Doc::status).toList();
    }

    private static String endOfTheCallAbortedByTheError(StateMachine<Doc, DocStatus, DocTransition> machine, Doc doc,
            AssertionError broken) {
        try {
            return machine.execute(doc, SUBMIT).status().name();
        } catch (TransitionAbortedException error) {
            return ABORTED_BY + named(error.getCause(), broken);
        }
    }

    /**
     * A checked exception from one element's action is an abort like any other: FAIL_FAST stops on it, COLLECT
     * aggregates it, and either way none of the elements commits.
     */
    @Test
    void aNestedCheckedExceptionInsideCascadeAllPoisonsTheTransaction() {
        IOException shipping = new IOException(SHIP_FAILED);
        List<String> ends = new ArrayList<>();
        for (CascadePolicy policy : CascadePolicy.values()) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
            Doc doc = new Doc(1, DRAFT);
            Doc failing = new Doc(13, REVIEW);
            List<Doc> peers = List.of(new Doc(11, REVIEW), new Doc(12, REVIEW), failing);
            publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                if (ctx.entity() == failing) {
                    throw Sneaky.raise(shipping);
                }
                return ActionOutcome.ok();
            };
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    ctx.cascadeAll(DOCS, peers, PUBLISH, policy));
            String end;
            try {
                end = machine.execute(doc, SUBMIT).status().name();
            } catch (TransitionAbortedException error) {
                end = error.getClass().getSimpleName();
            }
            ends.add(cascadeEnd(policy, end, caught.get().getClass().getSimpleName(), doc, peers));
        }
        assertEquals(List.of(
                "FAIL_FAST: TransitionAbortedException, parent caught TransitionAbortedException, DRAFT,"
                        + " [REVIEW, REVIEW, REVIEW]",
                "COLLECT: CascadeException, parent caught CascadeException, DRAFT, [REVIEW, REVIEW, REVIEW]"), ends);
    }

    /**
     * The root catches the failed cascade, then throws an exception its failsOn lists. The failure route would commit
     * the poisoned unit of work, so the poison is thrown instead, and no recovery action runs.
     */
    @Test
    void aFailsOnExceptionAfterACaughtCascadeFailureThrowsThePoisonInsteadOfRecovering() {
        inStock.verdict = (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.reject(OUT_OF_STOCK);
        List<String> ends = new ArrayList<>();
        for (boolean discardRuns : List.of(false, true)) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(discardRuns);
            Doc doc = new Doc(1, DRAFT);
            Doc peer = new Doc(2, REVIEW);
            AtomicReference<Throwable> poison = new AtomicReference<>();
            submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                try {
                    ctx.cascade(DOCS, peer, PUBLISH);
                } catch (TransitionAbortedException rejected) {
                    poison.set(rejected);
                    throw new GatewayException(DECLINED);
                }
                return ActionOutcome.ok();
            };
            discard.calls.clear();
            String end;
            try {
                end = machine.execute(doc, SUBMIT).status().name();
            } catch (TransitionAbortedException error) {
                end = error == poison.get() ? nameOfThePoison(error) : error.getMessage();
            }
            ends.add("discard runs " + discardRuns + ": " + end + ", " + doc.status() + ", discard ran "
                    + discard.calls.size());
        }
        assertEquals(List.of("discard runs false: the poison, DRAFT, discard ran 0",
                "discard runs true: the poison, DRAFT, discard ran 0"), ends);
    }

    /** {@code the poison}, when {@code error} says which guard rejected the peer, or else its whole message. */
    private static String nameOfThePoison(TransitionAbortedException error) {
        return error.getMessage().contains("rejected inside a cascade by guard InStock: out of stock")
                ? THE_POISON : error.getMessage();
    }

    /** An unknown facade is the same wiring error as an unknown key: inside a cascade, both poison. */
    @Test
    void anUnknownFacadeInACascadePoisonsLikeAnUnknownKeyAndReachesTheActionAsAnAbort() {
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
        Doc peer = new Doc(2, REVIEW);
        List<Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascades = List.of(
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                        ctx.cascade(Facades.Docs.class, peer, PUBLISH),
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                        ctx.cascadeAll(Facades.Docs.class, List.of(peer), PUBLISH, CascadePolicy.FAIL_FAST));
        for (Consumer<TransitionContext<Doc, DocStatus, DocTransition>> cascade : cascades) {
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, cascade);
            Doc doc = new Doc(1, DRAFT);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> machine.execute(doc, SUBMIT));
            assertSame(caught.get(), error);
            assertInstanceOf(UnknownFacadeException.class, error.getCause());
            assertEquals(CallPhase.ACTION, error.phase());
            assertEquals(DRAFT, doc.status());
            assertEquals(REVIEW, peer.status());
        }
    }

    /** A cascade of {@code elements} peers to an unknown machine, and the refusal its way to name it gets. */
    private record UnknownCascade(Way way, int elements, Class<? extends StateMachineException> refusal,
                                  Consumer<TransitionContext<Doc, DocStatus, DocTransition>> run) {

        String label() {
            return way + " over " + elements + " element(s)";
        }
    }

    /** Every way to name the unknown items machine: cascade by key or facade, then cascadeAll under each policy. */
    private static List<UnknownCascade> cascadesToAnUnknownMachine(Item item) {
        List<UnknownCascade> cascades = new ArrayList<>();
        cascades.add(new UnknownCascade(Way.single(Naming.KEY), 1, UnknownPeerMachineException.class,
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                        ctx.cascade(ITEMS, item, ItemTransition.PACK)));
        cascades.add(new UnknownCascade(Way.single(Naming.FACADE), 1, UnknownFacadeException.class,
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                        ctx.cascade(Facades.Items.class, item, ItemTransition.PACK)));
        for (CascadePolicy policy : CascadePolicy.values()) {
            for (List<Item> peers : List.of(List.<Item>of(), List.of(item))) {
                cascades.add(new UnknownCascade(Way.all(Naming.KEY, policy), peers.size(),
                        UnknownPeerMachineException.class,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                ctx.cascadeAll(ITEMS, peers, ItemTransition.PACK, policy)));
                cascades.add(new UnknownCascade(Way.all(Naming.FACADE, policy), peers.size(),
                        UnknownFacadeException.class,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                ctx.cascadeAll(Facades.Items.class, peers, ItemTransition.PACK, policy)));
            }
        }
        return cascades;
    }

    /**
     * An unknown machine is one wiring error, whichever way a cascade names it and whatever valid elements its
     * collection holds: cascade and cascadeAll, by key or by facade type, under either policy, over no element or one,
     * refuse it and poison, so the root does not commit although its action catches the refusal.
     */
    @Test
    void anUnknownMachineIsRefusedAndPoisonsWhateverValidElementsItsCollectionHolds() {
        Item item = new Item(1, ItemStatus.PACKING, Optional.empty());
        List<String> ends = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (UnknownCascade cascade : cascadesToAnUnknownMachine(item)) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, cascade.run());
            Doc doc = new Doc(1, DRAFT);
            String end;
            try {
                end = machine.execute(doc, SUBMIT).status().name();
            } catch (StateMachineException error) {
                end = ThrownNames.withCause(error) + (error == caught.get()
                        ? ", the refusal the action caught" : ", the action caught " + caught.get());
            }
            ends.add(cascade.label() + ": " + end + ", " + doc.status() + ", " + item.status());
            expected.add(cascade.label() + ": TransitionAbortedException caused by " + cascade.refusal().getSimpleName()
                    + ", the refusal the action caught, DRAFT, PACKING");
        }
        assertEquals(expected, ends);
    }

    /** Pins the other half of the policy: a peer read stages nothing, so an unknown facade there does not poison. */
    @Test
    void anUnknownFacadeInAPeerReadDoesNotPoison() {
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
        AtomicReference<Throwable> caught = new AtomicReference<>();
        swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ctx.peer(Facades.Docs.class));
        Doc doc = new Doc(1, DRAFT);
        assertInstanceOf(Outcome.Applied.class, machine.execute(doc, SUBMIT));
        assertInstanceOf(UnknownFacadeException.class, caught.get());
        assertEquals(REVIEW, doc.status());
    }

    /**
     * An identifier from another machine's catalogue, which only code that bypasses generics can pass, is an argument
     * refusal: cascade and cascadeAll both refuse it before anything starts, so it stages nothing and poisons nothing.
     */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void aWrongCatalogueIdentifierIsRefusedWithoutPoisoning() {
        Doc peer = new Doc(2, REVIEW);
        Map<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascades = new LinkedHashMap<>();
        cascades.put(Way.single(Naming.KEY), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                ((TransitionContext) ctx).cascade(DOCS, peer, ItemTransition.PACK));
        for (CascadePolicy policy : CascadePolicy.values()) {
            cascades.put(Way.all(Naming.KEY, policy), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    ((TransitionContext) ctx).cascadeAll(DOCS, List.of(peer), ItemTransition.PACK, policy));
        }
        List<String> ends = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (Map.Entry<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascade
                : cascades.entrySet()) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, cascade.getValue());
            publish.calls.clear();
            Doc doc = new Doc(1, DRAFT);
            String end;
            try {
                end = machine.execute(doc, SUBMIT).status().name();
            } catch (TransitionAbortedException error) {
                end = error.getClass().getSimpleName() + " (" + error.getMessage() + ")";
            }
            ends.add(cascade.getKey() + ": " + end + caughtAndRan(caught)
                    + ", " + doc.status() + ", " + peer.status());
            expected.add(cascade.getKey() + ": " + FOREIGN_IDENTIFIER_REFUSED);
        }
        assertEquals(expected, ends);
    }

    /** A null element is refused like a null peer of cascade(...): up front, before any element runs or is staged. */
    @Test
    void cascadeAllRefusesANullElementBeforeAnyElementRuns() {
        List<String> ends = new ArrayList<>();
        for (CascadePolicy policy : CascadePolicy.values()) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
            Doc peer = new Doc(2, REVIEW);
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    ctx.cascadeAll(DOCS, Arrays.asList(peer, null), PUBLISH, policy));
            publish.calls.clear();
            Doc doc = new Doc(1, DRAFT);
            Outcome<Doc, DocStatus, DocTransition> outcome = machine.execute(doc, SUBMIT);
            ends.add(policy + ": root " + outcome.status().name() + caughtAndRan(caught) + ", doc " + doc.status()
                    + ", peer " + peer.status());
        }
        assertEquals(List.of(
                "FAIL_FAST: root APPLIED, caught java.lang.NullPointerException: peers contains a null element,"
                        + " publish ran 0, doc REVIEW, peer REVIEW",
                "COLLECT: root APPLIED, caught java.lang.NullPointerException: peers contains a null element,"
                        + " publish ran 0, doc REVIEW, peer REVIEW"), ends);
    }

    /**
     * Reading the collection is part of accepting cascadeAll's arguments: a collection that throws, an exception or
     * an Error, while cascadeAll copies it stops the call before the machine is resolved, by key or by facade type,
     * under either policy, whether it names a known machine or an unknown one. Nothing is staged, so nothing is
     * poisoned: no element runs, and an action that swallows what was thrown lets its root commit.
     */
    @Test
    void aCollectionThatCannotBeCopiedPoisonsNothingEvenWithAnUnknownMachine() {
        List<String> ends = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (Throwable failure : List.<Throwable>of(new IllegalStateException(COLLECTION_UNREADABLE),
                new AssertionError(COLLECTION_UNREADABLE))) {
            Map<Aimed, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascades = new LinkedHashMap<>();
            for (CascadePolicy policy : CascadePolicy.values()) {
                cascades.put(new Aimed(Way.all(Naming.KEY, policy), Target.KNOWN),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                ctx.cascadeAll(DOCS, new Unreadable<Doc>(failure), PUBLISH, policy));
                cascades.put(new Aimed(Way.all(Naming.KEY, policy), Target.UNKNOWN),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                ctx.cascadeAll(ITEMS, new Unreadable<Item>(failure), ItemTransition.PACK, policy));
                cascades.put(new Aimed(Way.all(Naming.FACADE, policy), Target.KNOWN),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                ctx.cascadeAll(Facades.Docs.class, new Unreadable<Doc>(failure), PUBLISH, policy));
                cascades.put(new Aimed(Way.all(Naming.FACADE, policy), Target.UNKNOWN),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ctx.cascadeAll(Facades.Items.class,
                                new Unreadable<Item>(failure), ItemTransition.PACK, policy));
            }
            for (Map.Entry<Aimed, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascade
                    : cascades.entrySet()) {
                StateMachine<Doc, DocStatus, DocTransition> machine = StateMachines.from(machine(false).definition())
                        .state(Doc::status, Doc::setStatus).as(Facades.Docs.class).build();
                AtomicReference<Throwable> caught = new AtomicReference<>();
                swallowing(caught, cascade.getValue());
                publish.calls.clear();
                Doc doc = new Doc(1, DRAFT);
                String end;
                try {
                    end = machine.execute(doc, SUBMIT).status().name();
                } catch (StateMachineException error) {
                    end = error.getClass().getSimpleName();
                }
                String label = failure.getClass().getSimpleName() + ", " + cascade.getKey();
                ends.add(label + ": " + end + caughtAndRan(caught)
                        + ", " + doc.status());
                expected.add(label + ": APPLIED, caught " + failure + ", publish ran 0, REVIEW");
            }
        }
        assertEquals(expected, ends);
    }

    /**
     * A null element is an argument refusal, so cascadeAll refuses it before it resolves the machine and poisons
     * nothing, whether it names an unknown machine by key or by facade type: an action that swallows the refusal lets
     * its root commit.
     */
    @Test
    void aNullElementIsRefusedBeforeAnUnknownMachineAndPoisonsNothing() {
        List<Item> withNull = Arrays.asList(new Item(1, ItemStatus.PACKING, Optional.empty()), null);
        Map<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascades = new LinkedHashMap<>();
        for (CascadePolicy policy : CascadePolicy.values()) {
            cascades.put(Way.all(Naming.KEY, policy), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    ctx.cascadeAll(ITEMS, withNull, ItemTransition.PACK, policy));
            cascades.put(Way.all(Naming.FACADE, policy), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    ctx.cascadeAll(Facades.Items.class, withNull, ItemTransition.PACK, policy));
        }
        List<String> ends = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (Map.Entry<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascade
                : cascades.entrySet()) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, cascade.getValue());
            Doc doc = new Doc(1, DRAFT);
            String end;
            try {
                end = machine.execute(doc, SUBMIT).status().name();
            } catch (StateMachineException error) {
                end = error.getClass().getSimpleName();
            }
            ends.add(cascade.getKey() + ": " + end + ", caught " + caught.get() + ", " + doc.status());
            expected.add(cascade.getKey() + ": APPLIED, caught java.lang.NullPointerException: peers contains a null"
                    + " element, REVIEW");
        }
        assertEquals(expected, ends);
    }

    /**
     * An identifier from another catalogue, which only code that bypasses generics can pass, is refused without
     * poisoning as soon as the catalogue of the machine the cascade names is known. A key carries that catalogue, so
     * the identifier is refused before the machine is looked up, even for an unknown key, and the root commits. A
     * facade type that names no machine has no catalogue to check the identifier against, so the unknown facade is
     * refused first, and it poisons: the action and the caller receive the abort that carries it.
     */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void aForeignIdentifierIsRefusedAsSoonAsTheCatalogueOfItsMachineIsKnown() {
        Item item = new Item(1, ItemStatus.PACKING, Optional.empty());
        Map<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascades = new LinkedHashMap<>();
        cascades.put(Way.single(Naming.KEY), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                ((TransitionContext) ctx).cascade(ITEMS, item, PUBLISH));
        cascades.put(Way.all(Naming.KEY, CascadePolicy.FAIL_FAST),
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                ((TransitionContext) ctx).cascadeAll(ITEMS, List.of(item), PUBLISH, CascadePolicy.FAIL_FAST));
        cascades.put(Way.single(Naming.FACADE), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                ((TransitionContext) ctx).cascade(Facades.Items.class, item, PUBLISH));
        cascades.put(Way.all(Naming.FACADE, CascadePolicy.FAIL_FAST),
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                ((TransitionContext) ctx).cascadeAll(Facades.Items.class, List.of(item), PUBLISH,
                        CascadePolicy.FAIL_FAST));
        List<String> ends = new ArrayList<>();
        for (Map.Entry<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascade
                : cascades.entrySet()) {
            StateMachine<Doc, DocStatus, DocTransition> machine = machine(false);
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, cascade.getValue());
            Doc doc = new Doc(1, DRAFT);
            String end;
            try {
                end = machine.execute(doc, SUBMIT).status().name();
            } catch (StateMachineException error) {
                end = ThrownNames.withCause(error);
            }
            ends.add(cascade.getKey() + ": " + end + ", caught " + caught.get().getClass().getSimpleName() + ", "
                    + doc.status());
        }
        assertEquals(List.of("cascade by key: APPLIED, caught IllegalArgumentException, REVIEW",
                "cascadeAll by key, FAIL_FAST: APPLIED, caught IllegalArgumentException, REVIEW",
                "cascade by facade: TransitionAbortedException caused by UnknownFacadeException, caught"
                        + " TransitionAbortedException, DRAFT",
                "cascadeAll by facade, FAIL_FAST: TransitionAbortedException caused by UnknownFacadeException, caught"
                        + " TransitionAbortedException, DRAFT"), ends);
    }

    /**
     * A facade type that names a machine gives its catalogue once it resolves: an identifier from another catalogue,
     * which only code that bypasses generics can pass, is then refused as it is with a key, before anything starts,
     * and poisons nothing, for cascade and for cascadeAll under either policy.
     */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void aForeignIdentifierWithARegisteredFacadeIsRefusedWithoutPoisoning() {
        Doc peer = new Doc(2, REVIEW);
        Map<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascades = new LinkedHashMap<>();
        cascades.put(Way.single(Naming.FACADE), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                ((TransitionContext) ctx).cascade(Facades.Docs.class, peer, ItemTransition.PACK));
        for (CascadePolicy policy : CascadePolicy.values()) {
            cascades.put(Way.all(Naming.FACADE, policy), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    ((TransitionContext) ctx).cascadeAll(Facades.Docs.class, List.of(peer), ItemTransition.PACK,
                            policy));
        }
        List<String> ends = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (Map.Entry<Way, Consumer<TransitionContext<Doc, DocStatus, DocTransition>>> cascade
                : cascades.entrySet()) {
            StateMachine<Doc, DocStatus, DocTransition> machine = StateMachines.from(machine(false).definition())
                    .state(Doc::status, Doc::setStatus).as(Facades.Docs.class).build();
            AtomicReference<Throwable> caught = new AtomicReference<>();
            swallowing(caught, cascade.getValue());
            publish.calls.clear();
            Doc doc = new Doc(1, DRAFT);
            String end;
            try {
                end = machine.execute(doc, SUBMIT).status().name();
            } catch (StateMachineException error) {
                end = error.getClass().getSimpleName() + " (" + error.getMessage() + ")";
            }
            ends.add(cascade.getKey() + ": " + end + caughtAndRan(caught) + ", " + doc.status() + ", " + peer.status());
            expected.add(cascade.getKey() + ": " + FOREIGN_IDENTIFIER_REFUSED);
        }
        assertEquals(expected, ends);
    }

    /**
     * cascadeAll runs by key and by facade type, under either policy, and the first element's action changes the
     * collection it was given: it adds an element, or it removes itself. cascadeAll runs the elements the collection
     * held when it was called, all of them and nothing added since, and returns their outcomes, so the root commits
     * the whole batch. Iterating the live collection instead ends the batch early on a removal, and throws
     * ConcurrentModificationException between two elements on an addition, where nothing poisons: either way the
     * root, whose action catches whatever cascadeAll throws, commits the first element alone.
     */
    @Test
    void aCollectionChangedDuringCascadeAllRunsTheElementsItHeldWhenCalled() {
        List<String> ends = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (Naming naming : Naming.values()) {
            for (CascadePolicy policy : CascadePolicy.values()) {
                Way way = Way.all(naming, policy);
                for (boolean grows : List.of(true, false)) {
                    ends.add(runWithACollectionThatChanges(way, grows));
                    expected.add(labelOfTheChange(way, grows)
                            + ": root APPLIED, caught nothing, outcomes 2, REVIEW, PUBLISHED, PUBLISHED,"
                            + " late REVIEW");
                }
            }
        }
        assertEquals(expected, ends);
    }

    private static String labelOfTheChange(Way way, boolean grows) {
        return way + (grows ? ", grows" : ", shrinks");
    }

    /** Cascades over a list that PUBLISH of the first element makes grow, or shrink, and says how it went. */
    private String runWithACollectionThatChanges(Way way, boolean grows) {
        StateMachine<Doc, DocStatus, DocTransition> machine = StateMachines.from(machine(false).definition())
                .state(Doc::status, Doc::setStatus).as(Facades.Docs.class).build();
        Doc doc = new Doc(1, DRAFT);
        Doc first = new Doc(11, REVIEW);
        Doc second = new Doc(12, REVIEW);
        Doc late = LATE.doc(REVIEW);
        List<Doc> peers = new ArrayList<>(List.of(first, second));
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            changeThePeersWhenTheFirstRuns(ctx, first, late, peers, grows);
            return ActionOutcome.ok();
        };
        AtomicReference<Throwable> caught = new AtomicReference<>();
        AtomicReference<Integer> outcomes = new AtomicReference<>();
        CascadePolicy policy = way.policy().orElseThrow();
        swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> outcomes.set(
                way.naming() == Naming.FACADE
                ? ctx.cascadeAll(Facades.Docs.class, peers, PUBLISH, policy).size()
                : ctx.cascadeAll(DOCS, peers, PUBLISH, policy).size()));
        String end;
        try {
            end = machine.execute(doc, SUBMIT).status().name();
        } catch (StateMachineException error) {
            end = error.getClass().getSimpleName();
        }
        return labelOfTheChange(way, grows) + ": root " + end + ", caught "
                + (caught.get() == null ? Thrown.NOTHING : caught.get().getClass().getSimpleName())
                + ", outcomes " + outcomes.get() + ", " + doc.status() + ", " + first.status() + ", "
                + second.status() + ", late " + late.status();
    }

    private static void changeThePeersWhenTheFirstRuns(TransitionContext<Doc, DocStatus, DocTransition> ctx,
            Doc first, Doc late, List<Doc> peers, boolean grows) {
        if (ctx.entity() == first) {
            if (grows) {
                peers.add(late);
            } else {
                peers.remove(first);
            }
        }
    }

    /** Once the call is poisoned, cascadeAll by facade refuses before it reads the collection. */
    @Test
    void aCascadeAllByFacadeOfAPoisonedCallIsRefusedBeforeItsElementsAreRead() {
        AtomicReference<Throwable> first = new AtomicReference<>();
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            first.set(assertThrows(TransitionAbortedException.class,
                    () -> ctx.cascade(DOCS, new Doc(2, DRAFT), PUBLISH)));
            PoisonedUnitOfWorkException refused = assertThrows(PoisonedUnitOfWorkException.class,
                    () -> ctx.cascadeAll(Facades.Docs.class, Arrays.asList((Doc) null), PUBLISH,
                            CascadePolicy.FAIL_FAST));
            assertSame(first.get(), refused.original());
            return ActionOutcome.ok();
        };
        assertSame(assertThrows(TransitionAbortedException.class,
                () -> machine(false).execute(new Doc(1, DRAFT), SUBMIT)), first.get());
    }

    /**
     * A guard of a peer that cascades through the context its caller's action kept, and lets the failure of that
     * cascade through, ends its own step in that very failure, not in an abort of the guard that wraps it.
     */
    @Test
    void aGuardThatLetsAFailureOfTheCallThroughEndsItsStepInThatFailure() {
        AtomicReference<TransitionContext<Doc, DocStatus, DocTransition>> kept = new AtomicReference<>();
        AtomicReference<Throwable> inner = new AtomicReference<>();
        inStock.verdict = (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                kept.get().cascade(DOCS, new Doc(3, DRAFT), PUBLISH);
            } catch (TransitionAbortedException aborted) {
                inner.set(aborted);
                throw aborted;
            }
            return GuardResult.pass();
        };
        AtomicReference<Throwable> caught = new AtomicReference<>();
        swallowing(caught, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            kept.set(ctx);
            ctx.cascade(DOCS, new Doc(2, REVIEW), PUBLISH);
        });
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine(false).execute(new Doc(1, DRAFT), SUBMIT));
        assertInstanceOf(TransitionAbortedException.class, inner.get());
        assertSame(inner.get(), caught.get());
        assertSame(inner.get(), error);
    }

    /**
     * A guard's context kept until the call is poisoned refuses a peer read with an abort of the guard's own step:
     * the machine, the entity and the edge it guarded, not those of the action that asks.
     */
    @Test
    void aKeptGuardContextRefusesAPeerReadOfAPoisonedCallNamingItsOwnStep() {
        Doc doc = new Doc(1, DRAFT);
        Doc peer = new Doc(2, REVIEW);
        AtomicReference<GuardContext<Doc, DocStatus, DocTransition>> kept = new AtomicReference<>();
        inStock.verdict = (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
            kept.set(ctx);
            return GuardResult.pass();
        };
        AtomicReference<PoisonedUnitOfWorkException> refused = new AtomicReference<>();
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            ctx.cascade(DOCS, peer, PUBLISH);
            assertThrows(TransitionAbortedException.class, () -> ctx.cascade(DOCS, new Doc(3, DRAFT), PUBLISH));
            refused.set(assertThrows(PoisonedUnitOfWorkException.class, () -> kept.get().peer(DOCS)));
            return ActionOutcome.ok();
        };
        assertThrows(TransitionAbortedException.class, () -> machine(false).execute(doc, SUBMIT));
        assertEquals(DOCS, refused.get().key());
        assertSame(peer, refused.get().entity());
        assertEquals(Optional.of(REVIEW), refused.get().from());
        assertEquals(Optional.of(PUBLISH), refused.get().transition());
        assertEquals(Optional.of(PUBLISHED), refused.get().to());
    }
}
