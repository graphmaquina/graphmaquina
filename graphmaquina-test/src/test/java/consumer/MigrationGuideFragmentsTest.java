package consumer;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.JavaFileObject;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

/**
 * Builds and runs the Java blocks of the guide's two migration pages against locally staged Maven artifacts. Every
 * block is on the patterns page, {@code migration-patterns.md}; the concept page,
 * {@code migrate-from-another-library.md}, holds none, and {@link #everyJavaBlockIsCompiled()} counts the blocks of
 * both. The blocks are cut out verbatim and
 * written into a temporary Gradle project whose scripts come from the {@code installation.md} and {@code quickstart.md}
 * pages, as {@link ReadmeQuickstartTest} writes them, with one package per pattern. Each file starts with its package,
 * static imports of the constants of the package's other enums, and the imports the blocks leave out. A block that
 * declares whole types is written as it is; a block that is a facade member, a facade annotation or statements is
 * wrapped in the facade or the method its section names. Around the blocks, this test writes the entities, enums,
 * facades and sets that each section describes in prose, and one JUnit test per pattern that checks what the guide says
 * the pattern does, such as the automatic block on an arrival with no deferred request. The GraphMaquina Gradle plugin
 * generates the typed vocabulary, and the project's {@code test} task runs those JUnit tests. A heading or block that
 * cannot be found fails the test instead of building nothing. The pages' directory, the Gradle executable, the
 * repository and the release come from the system properties that {@code publishedArtifactTest} sets.
 */
class MigrationGuideFragmentsTest {

    /** The Java blocks of both migration pages, all on the patterns page; each one is built below. */
    private static final int MIGRATION_BLOCKS = 12;

    private static final String ENTRY_EXIT = "## Entry and exit actions";
    private static final String RESUME = "### Resume a flat machine";
    private static final String RESTORE = "### Restore a sub-machine";
    private static final String REGIONS = "## Parallel regions";
    private static final String TIMERS = "## Timers";
    private static final String DEFERRED = "## Deferred events";

    /** A section of the patterns page and the number of Java blocks it holds. */
    private record Section(String heading, int blocks) { }

    private static final List<Section> SECTIONS = List.of(new Section(ENTRY_EXIT, 1), new Section(RESUME, 2),
            new Section(RESTORE, 1), new Section(REGIONS, 2), new Section(TIMERS, 3), new Section(DEFERRED, 3));

    private static final String BASE = "com/example/migration/";
    private static final Pattern TYPE = Pattern.compile(
            "^(?:public )?(?:final )?(?:class|interface|enum|record) (\\w+)", Pattern.MULTILINE);
    private static final Pattern ONE_LINE_ENUM = Pattern.compile("^public enum \\w+ \\{.*}$");
    private static final Pattern TEST_METHOD = Pattern.compile("@Test\\s+void (\\w+)\\(");

    private static final String IMPORTS = """
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphGuard;
            import io.github.graphmaquina.annotation.GraphHook;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.annotation.GraphProperty;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.CommitContext;
            import io.github.graphmaquina.api.GuardContext;
            import io.github.graphmaquina.api.GuardResult;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Machines;
            import io.github.graphmaquina.api.Outcome;
            import io.github.graphmaquina.api.OutcomeCode;
            import io.github.graphmaquina.api.RejectionReason;
            import io.github.graphmaquina.api.TransitionContext;
            import java.time.Duration;
            import java.time.Instant;
            import java.time.InstantSource;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.Objects;
            import java.util.concurrent.Executors;
            import java.util.concurrent.ScheduledExecutorService;
            import java.util.concurrent.TimeUnit;
            """;

    private static final String TEST_IMPORTS = """
            import static io.github.graphmaquina.test.GraphAssertions.assertThat;
            import static org.junit.jupiter.api.Assertions.assertEquals;
            import static org.junit.jupiter.api.Assertions.assertThrows;
            import static org.junit.jupiter.api.Assertions.assertTrue;

            import io.github.graphmaquina.api.IgnoreReason;
            import io.github.graphmaquina.api.SubmachineStart;
            import io.github.graphmaquina.api.TransitionRecord;
            import io.github.graphmaquina.error.AfterCommitException;
            import io.github.graphmaquina.error.TransitionAbortedException;
            import io.github.graphmaquina.name.GuardName;
            import java.util.concurrent.atomic.AtomicReference;
            import org.junit.jupiter.api.AfterEach;
            import org.junit.jupiter.api.Test;
            """;

    // --- "Entry and exit actions": the document machine around the guide's DocumentLifecycle hook
    private static final String LIFECYCLE_FIXTURES = """
            public enum DocumentState { DRAFT, REVIEW, PUBLISHED }
            public enum DocumentTransition { SUBMIT, COMMENT, PUBLISH, SEND_BACK, WITHDRAW }
            public enum DocumentRefusal implements RejectionReason {
                SUBMIT_FIRST("submit the document"),
                IN_REVIEW("publish, comment on or withdraw the document"),
                NO_TITLE("a document needs a title");

                private final String text;

                DocumentRefusal(String text) { this.text = text; }

                @Override
                public String text() { return text; }
            }
            public final class Document {
                @GraphProperty
                private final String id;

                @GraphProperty
                private DocumentState state = DocumentState.DRAFT;

                private final String title;
                private final boolean publishable;

                public Document(String id, String title, boolean publishable) {
                    this.id = id;
                    this.title = title;
                    this.publishable = publishable;
                }

                public String getId() { return id; }
                public DocumentState getState() { return state; }
                public void setState(DocumentState state) { this.state = state; }
                public String getTitle() { return title; }
                public boolean isPublishable() { return publishable; }
            }
            public interface ReviewBoard {
                void assign(Document document);

                void release(Document document);
            }
            public final class DocumentRules {
                private DocumentRules() { }

                @GraphGuard
                public static GuardResult hasTitle(GuardContext<Document, DocumentState, DocumentTransition> ctx) {
                    return ctx.entity().getTitle().isBlank()
                            ? GuardResult.reject(DocumentRefusal.NO_TITLE)
                            : GuardResult.pass();
                }

                @GraphAction
                public static ActionOutcome publish(
                        TransitionContext<Document, DocumentState, DocumentTransition> ctx) {
                    return ctx.entity().isPublishable()
                            ? ActionOutcome.ok()
                            : ActionOutcome.failed("the document is not ready");
                }

                // the own hook of WITHDRAW, which replaces the default one
                @GraphHook
                public static void withdrawn(Document document) { }
            }
            @GenerateGraphApi(reasons = DocumentRefusal.class)
            @DocumentsGraph.Definition(
                initial = DRAFT,
                terminals = PUBLISHED,
                allowsCycle = REVIEW,
                state = DocumentRefs.State.class,
                id = DocumentRefs.Id.class,
                afterCommit = DocumentLifecycleRefs.OnHop.class)
            @DocumentsGraph.StatePolicy(state = DRAFT, otherwise = DocumentRefusal.SUBMIT_FIRST)
            @DocumentsGraph.StatePolicy(state = REVIEW, otherwise = DocumentRefusal.IN_REVIEW)
            @DocumentsGraph.Transition(id = SEND_BACK, from = REVIEW, to = DRAFT)
            public interface Documents extends Machine<Document, DocumentState, DocumentTransition> {
                @DocumentsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW,
                    guards = DocumentRulesRefs.HasTitle.class)
                Outcome<Document, DocumentState, DocumentTransition> submit(Document document);

                @DocumentsGraph.Transition(id = COMMENT, from = REVIEW, to = REVIEW)
                Outcome<Document, DocumentState, DocumentTransition> comment(Document document);

                @DocumentsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED,
                    action = DocumentRulesRefs.Publish.class, onFailure = SEND_BACK)
                Outcome<Document, DocumentState, DocumentTransition> publish(Document document);

                @DocumentsGraph.Transition(id = WITHDRAW, from = REVIEW, to = DRAFT,
                    afterCommit = DocumentRulesRefs.Withdrawn.class)
                Outcome<Document, DocumentState, DocumentTransition> withdraw(Document document);
            }
            @StateGraphs
            public interface DocumentMachines extends Machines {
                Documents documents();
            }
            """;

    private static final String LIFECYCLE_TEST = """
            final class RecordingBoard implements ReviewBoard {
                final List<String> calls = new ArrayList<>();
                boolean busy;

                @Override
                public void assign(Document document) {
                    if (busy) {
                        throw new IllegalStateException("no reviewer is free");
                    }
                    calls.add("assign " + document.getId());
                }

                @Override
                public void release(Document document) {
                    calls.add("release " + document.getId());
                }
            }
            class DocumentLifecycleTest {
                private final RecordingBoard board = new RecordingBoard();
                private final DocumentMachines machines =
                        DocumentMachinesRuntime.builder(new DocumentLifecycle(board)).build();
                private final Documents documents = machines.documents();

                @AfterEach
                void close() {
                    machines.close();
                }

                @Test
                void theHookRunsTheExitAndEntryActionsOfEachCommittedHop() {
                    Document document = new Document("D1", "Spec", true);
                    // the first call commits its own hop only: nothing ran for the initial state before it
                    Outcome<Document, DocumentState, DocumentTransition> submitted = documents.submit(document);
                    assertEquals(List.of("DRAFT SUBMIT REVIEW"), submitted.records().stream()
                            .map((TransitionRecord<?, ?, ?> hop) -> hop.from() + " " + hop.transition() + " "
                                    + hop.to())
                            .toList());
                    assertEquals(List.of("assign D1"), board.calls);
                    documents.publish(document);
                    assertEquals(List.of("assign D1", "release D1"), board.calls);
                }

                @Test
                void aRefusedRequestRunsNothing() {
                    Document untitled = new Document("D2", "", true);
                    assertThat(documents.submit(untitled)).isRejected()
                            .isRejectedByGuardNamed(DocumentRulesRefs.HasTitle.NAME);
                    assertThat(documents.publish(untitled)).isRejected().hasNoTransition();
                    assertEquals(List.of(), board.calls);
                }

                @Test
                void aFailureRouteRunsTheExitActionToo() {
                    Document document = new Document("D3", "Spec", false);
                    documents.submit(document);
                    assertThat(documents.publish(document)).isFailed().hasFailureTransition(SEND_BACK).movedTo(DRAFT);
                    assertEquals(List.of("assign D3", "release D3"), board.calls);
                }

                @Test
                void theDispatcherSkipsASelfLoop() {
                    Document document = new Document("D4", "Spec", true);
                    documents.submit(document);
                    assertThat(documents.comment(document)).isApplied().movedTo(REVIEW);
                    assertEquals(List.of("assign D4"), board.calls);
                }

                @Test
                void anEdgeWithItsOwnHookDoesNotRunTheDefaultOne() {
                    Document document = new Document("D5", "Spec", true);
                    documents.submit(document);
                    assertThat(documents.withdraw(document)).isApplied().movedTo(DRAFT);
                    assertEquals(List.of("assign D5"), board.calls);
                }

                @Test
                void aThrowingEntryActionCannotVetoTheMove() {
                    board.busy = true;
                    Document document = new Document("D6", "Spec", true);
                    assertThrows(AfterCommitException.class, () -> documents.submit(document));
                    assertEquals(REVIEW, document.getState());
                }
            }
            """;

    // --- "Resume a flat machine": the wizard entity, its enums and its set around the guide's machine
    private static final String WIZARD_FIXTURES = """
            public enum WizardState { STEP_ONE, STEP_TWO, PAUSED, RESUMING, DONE }
            public enum WizardTransition { NEXT, FINISH, PAUSE, RESUME, BACK_TO_ONE, BACK_TO_TWO }
            public enum WizardRefusal implements RejectionReason {
                NEXT_OR_PAUSE("go on to step two or pause"),
                FINISH_OR_PAUSE("finish or pause"),
                RESUME_FIRST("resume the wizard"),
                RETURNING("the wizard is returning to its step"),
                PAUSED_ELSEWHERE("the wizard was paused at another step");

                private final String text;

                WizardRefusal(String text) { this.text = text; }

                @Override
                public String text() { return text; }
            }
            public final class Wizard {
                @GraphProperty
                private final String id;

                @GraphProperty
                private WizardState state = WizardState.STEP_ONE;

                private WizardState resumeAt = WizardState.STEP_ONE;

                public Wizard(String id) {
                    this.id = id;
                }

                public String getId() { return id; }
                public WizardState getState() { return state; }
                public void setState(WizardState state) { this.state = state; }
                public WizardState getResumeAt() { return resumeAt; }
                public void setResumeAt(WizardState resumeAt) { this.resumeAt = resumeAt; }
            }
            @StateGraphs
            public interface WizardMachines extends Machines {
                Wizards wizards();
            }
            """;

    private static final String WIZARD_TEST = """
            class WizardResumeTest {
                private final WizardMachines machines = WizardMachinesRuntime.builder(new WizardActions()).build();
                private final Wizards wizards = machines.wizards();

                @AfterEach
                void close() {
                    machines.close();
                }

                @Test
                void resumeReportsTheIntermediateStateAndReturnsToStepTwo() {
                    Wizard wizard = new Wizard("W1");
                    wizards.next(wizard);
                    wizards.pause(wizard);
                    assertEquals(STEP_TWO, wizard.getResumeAt());
                    assertThat(wizards.resume(wizard)).isApplied().movedTo(RESUMING)
                            .hasEntityState(Wizard::getState, STEP_TWO)
                            .automaticSteps().forEntity(WizardsRuntime.KEY, wizard).single()
                            .isDone().outcome().isApplied().requestedTransition(BACK_TO_TWO);
                }

                @Test
                void resumeReturnsToStepOne() {
                    Wizard wizard = new Wizard("W2");
                    // a step an earlier pause stored, which the hook of this pause must replace
                    wizard.setResumeAt(STEP_TWO);
                    wizards.pause(wizard);
                    assertEquals(STEP_ONE, wizard.getResumeAt());
                    assertThat(wizards.resume(wizard)).isApplied().movedTo(RESUMING)
                            .hasEntityState(Wizard::getState, STEP_ONE)
                            .automaticSteps().forEntity(WizardsRuntime.KEY, wizard).single()
                            .isDone().outcome().isApplied().requestedTransition(BACK_TO_ONE);
                }
            }
            """;

    // --- "Restore a sub-machine": the application, its checks sub-machine and its set around the guide's host
    private static final String RESTORE_FIXTURES = """
            public enum ApplicationStatus { DRAFT, CHECKS, ON_HOLD, APPROVED }
            public enum ApplicationTransition { START, HOLD, RESUME, CHECKED }
            public enum CheckStatus { IDENTITY, INCOME, DONE }
            public enum CheckTransition { VERIFY_IDENTITY, VERIFY_INCOME, RESTORE_INCOME }
            public enum ApplicationRefusal implements RejectionReason {
                START_FIRST("start the checks"),
                CHECKS_DECIDE("the checks decide, or hold the application"),
                RESUME_FIRST("resume the application");

                private final String text;

                ApplicationRefusal(String text) { this.text = text; }

                @Override
                public String text() { return text; }
            }
            public enum CheckRefusal implements RejectionReason {
                IDENTITY_FIRST("verify the identity"),
                INCOME_FIRST("verify the income"),
                PROOF_GONE("the income proof is gone");

                private final String text;

                CheckRefusal(String text) { this.text = text; }

                @Override
                public String text() { return text; }
            }
            public final class Application {
                @GraphProperty
                private final String id;

                @GraphProperty
                private ApplicationStatus status = ApplicationStatus.DRAFT;

                @GraphProperty
                private CheckStatus check = CheckStatus.IDENTITY;

                private CheckStatus resumeCheckAt = CheckStatus.IDENTITY;
                private boolean incomeProofKept = true;

                public Application(String id) {
                    this.id = id;
                }

                public String getId() { return id; }
                public ApplicationStatus getStatus() { return status; }
                public void setStatus(ApplicationStatus status) { this.status = status; }
                public CheckStatus getCheck() { return check; }
                public void setCheck(CheckStatus check) { this.check = check; }
                public CheckStatus getResumeCheckAt() { return resumeCheckAt; }
                public void setResumeCheckAt(CheckStatus resumeCheckAt) { this.resumeCheckAt = resumeCheckAt; }
                public boolean isIncomeProofKept() { return incomeProofKept; }
                public void setIncomeProofKept(boolean incomeProofKept) { this.incomeProofKept = incomeProofKept; }
            }
            public final class CheckRules {
                private CheckRules() { }

                @GraphGuard
                public static GuardResult incomeProofKept(
                        GuardContext<Application, CheckStatus, CheckTransition> ctx) {
                    return ctx.entity().isIncomeProofKept()
                            ? GuardResult.pass()
                            : GuardResult.reject(CheckRefusal.PROOF_GONE);
                }
            }
            @GenerateGraphApi(reasons = CheckRefusal.class)
            @ChecksGraph.Definition(
                initial = IDENTITY,
                terminals = DONE,
                state = ApplicationRefs.Check.class,
                id = ApplicationRefs.Id.class)
            @ChecksGraph.StatePolicy(state = IDENTITY, otherwise = CheckRefusal.IDENTITY_FIRST)
            @ChecksGraph.StatePolicy(state = INCOME, otherwise = CheckRefusal.INCOME_FIRST)
            @ChecksGraph.Transition(id = RESTORE_INCOME, from = IDENTITY, to = INCOME,
                guards = CheckRulesRefs.IncomeProofKept.class)
            public interface Checks extends Machine<Application, CheckStatus, CheckTransition> {
                @ChecksGraph.Transition(id = VERIFY_IDENTITY, from = IDENTITY, to = INCOME)
                Outcome<Application, CheckStatus, CheckTransition> verifyIdentity(Application application);

                @ChecksGraph.Transition(id = VERIFY_INCOME, from = INCOME, to = DONE)
                Outcome<Application, CheckStatus, CheckTransition> verifyIncome(Application application);
            }
            @GenerateGraphApi(reasons = ApplicationRefusal.class)
            @GraphPeers(Checks.class)
            @ApplicationsGraph.Definition(
                initial = DRAFT,
                terminals = APPROVED,
                allowsCycle = ON_HOLD,
                state = ApplicationRefs.Status.class,
                id = ApplicationRefs.Id.class)
            @ApplicationsGraph.StatePolicy(state = DRAFT, otherwise = ApplicationRefusal.START_FIRST)
            @ApplicationsGraph.StatePolicy(state = CHECKS, otherwise = ApplicationRefusal.CHECKS_DECIDE)
            @ApplicationsGraph.StatePolicy(state = ON_HOLD, otherwise = ApplicationRefusal.RESUME_FIRST)
            @ApplicationsGraph.Transition(id = CHECKED, from = CHECKS, to = APPROVED)
            @ApplicationsChecks.Submachine(state = CHECKS,
                exits = @ApplicationsChecks.Exit(on = DONE, transition = CHECKED))
            public interface Applications extends Machine<Application, ApplicationStatus, ApplicationTransition> {
                @ApplicationsGraph.Transition(id = START, from = DRAFT, to = CHECKS)
                Outcome<Application, ApplicationStatus, ApplicationTransition> start(Application application);

                @ApplicationsGraph.Transition(id = HOLD, from = CHECKS, to = ON_HOLD,
                    afterCommit = CheckHistoryRefs.RememberCheck.class)
                Outcome<Application, ApplicationStatus, ApplicationTransition> hold(Application application);

                @ApplicationsGraph.Transition(id = RESUME, from = ON_HOLD, to = CHECKS,
                    action = CheckHistoryRefs.RestoreCheck.class)
                Outcome<Application, ApplicationStatus, ApplicationTransition> resume(Application application);
            }
            @StateGraphs
            public interface ApplicationMachines extends Machines {
                Applications applications();

                Checks checks();
            }
            """;

    private static final String RESTORE_TEST = """
            class CheckRestoreTest {
                private final ApplicationMachines machines = ApplicationMachinesRuntime.builder().build();

                @AfterEach
                void close() {
                    machines.close();
                }

                private Application heldAtIncome(String id) {
                    Application application = new Application(id);
                    machines.applications().start(application);
                    machines.checks().verifyIdentity(application);
                    machines.applications().hold(application);
                    return application;
                }

                private static List<String> hops(Outcome<?, ?, ?> outcome) {
                    return outcome.records().stream()
                            .map((TransitionRecord<?, ?, ?> hop) -> hop.transition() + "@" + hop.depth())
                            .toList();
                }

                @Test
                void resumeRestartsTheChecksAndRestoresTheirStepInTheSameCommit() {
                    Application application = heldAtIncome("A1");
                    assertEquals(INCOME, application.getResumeCheckAt());
                    Outcome<Application, ApplicationStatus, ApplicationTransition> resumed =
                            machines.applications().resume(application);
                    assertThat(resumed).isApplied().movedTo(CHECKS);
                    assertEquals(INCOME, application.getCheck());
                    assertEquals(1, resumed.starts().size());
                    SubmachineStart<?, ?, ?> start = resumed.starts().getFirst();
                    assertEquals(List.of(INCOME, IDENTITY), List.<Object>of(start.previous(), start.initial()));
                    assertEquals(List.of("RESUME@0", "RESTORE_INCOME@1"), hops(resumed));
                }

                @Test
                void withoutARememberedStepTheChecksRestartAtTheirInitialState() {
                    Application application = heldAtIncome("A2");
                    application.setResumeCheckAt(IDENTITY);
                    Outcome<Application, ApplicationStatus, ApplicationTransition> resumed =
                            machines.applications().resume(application);
                    assertEquals(IDENTITY, application.getCheck());
                    assertEquals(List.of("RESUME@0"), hops(resumed));
                }

                @Test
                void aRefusedRestoreAbortsTheResume() {
                    Application application = heldAtIncome("A3");
                    application.setIncomeProofKept(false);
                    assertThrows(TransitionAbortedException.class, () -> machines.applications().resume(application));
                    assertEquals(ON_HOLD, application.getStatus());
                    assertEquals(INCOME, application.getCheck());
                }
            }
            """;

    // --- "Parallel regions": the order and its enums around the guide's two regions, plus a third region
    private static final String REGION_FIXTURES = """
            public enum PaymentStatus { UNPAID, PAID }
            public enum PaymentTransition { PAY }
            public enum PackingStatus { PACKING, PACKED, SHIPPED }
            public enum PackingTransition { PACK, SHIP }
            public enum InvoiceStatus { OPEN, SENT }
            public enum InvoiceTransition { SEND }
            public enum OrderRefusal implements RejectionReason {
                PAY_FIRST("pay the order"),
                PACK_FIRST("pack the order"),
                SHIPS_ONCE_PAID("the order ships once it is paid"),
                NOT_PAID("the order is not paid"),
                SEND_FIRST("send the invoice");

                private final String text;

                OrderRefusal(String text) { this.text = text; }

                @Override
                public String text() { return text; }
            }
            public final class Order {
                @GraphProperty
                private final String id;

                @GraphProperty
                private PaymentStatus payment = PaymentStatus.UNPAID;

                @GraphProperty
                private PackingStatus packing = PackingStatus.PACKING;

                @GraphProperty
                private InvoiceStatus invoice = InvoiceStatus.OPEN;

                public Order(String id) {
                    this.id = id;
                }

                public String getId() { return id; }
                public PaymentStatus getPayment() { return payment; }
                public void setPayment(PaymentStatus payment) { this.payment = payment; }
                public PackingStatus getPacking() { return packing; }
                public void setPacking(PackingStatus packing) { this.packing = packing; }
                public InvoiceStatus getInvoice() { return invoice; }
                public void setInvoice(InvoiceStatus invoice) { this.invoice = invoice; }
            }
            // a third region, which only this test declares, to move the order without the two others
            @GenerateGraphApi(reasons = OrderRefusal.class)
            @OrderInvoicesGraph.Definition(
                initial = OPEN,
                terminals = SENT,
                state = OrderRefs.Invoice.class,
                id = OrderRefs.Id.class)
            @OrderInvoicesGraph.StatePolicy(state = OPEN, otherwise = OrderRefusal.SEND_FIRST)
            public interface OrderInvoices extends Machine<Order, InvoiceStatus, InvoiceTransition> {
                @OrderInvoicesGraph.Transition(id = SEND, from = OPEN, to = SENT)
                Outcome<Order, InvoiceStatus, InvoiceTransition> send(Order order);
            }
            @StateGraphs
            public interface OrderRegionsWithInvoices extends Machines {
                OrderPayments payments();

                OrderPacking packing();

                OrderInvoices invoices();
            }
            """;

    private static final String REGION_TEST = """
            class OrderRegionsTest {
                private final OrderRegions machines = OrderRegionsRuntime.builder().build();

                @AfterEach
                void close() {
                    machines.close();
                }

                private static List<String> hops(Outcome<?, ?, ?> outcome) {
                    return outcome.records().stream()
                            .map((TransitionRecord<?, ?, ?> hop) -> hop.transition() + "@" + hop.depth())
                            .toList();
                }

                @Test
                void thePaymentArrivingLastJoinsThroughItsCascade() {
                    Order order = new Order("O1");
                    assertThat(machines.packing().pack(order)).isApplied().movedTo(PACKED).automaticBlock()
                            .hasReason(IgnoreReason.NO_CANDIDATE_ADMITTED).rejections().single()
                            .transition(SHIP).isRejectedByGuardNamed(new GuardName("paid"))
                            .hasReason(OrderRefusal.NOT_PAID);
                    Outcome<Order, PaymentStatus, PaymentTransition> paid = machines.payments().pay(order);
                    assertThat(paid).isApplied().movedTo(PAID).automaticSteps().isEmpty();
                    assertEquals(SHIPPED, order.getPacking());
                    assertEquals(List.of("PAY@0", "SHIP@1"), hops(paid));
                }

                @Test
                void thePackingArrivingLastJoinsThroughItsAutomaticEdge() {
                    Order order = new Order("O2");
                    assertEquals(List.of("PAY@0"), hops(machines.payments().pay(order)));
                    assertEquals(PACKING, order.getPacking());
                    assertThat(machines.packing().pack(order)).isApplied().movedTo(PACKED)
                            .hasEntityState(Order::getPacking, SHIPPED)
                            .automaticSteps().forEntity(OrderPackingRuntime.KEY, order).single()
                            .isDone().outcome().isApplied().requestedTransition(SHIP);
                }

                @Test
                void aMoveOfAnotherRegionDoesNotTryTheJoinButAdvanceDoes() {
                    try (OrderRegionsWithInvoices regions = OrderRegionsWithInvoicesRuntime.builder().build()) {
                        Order order = new Order("O3");
                        regions.packing().pack(order);
                        // paid outside any call, as when the order is loaded
                        order.setPayment(PaymentStatus.PAID);
                        assertThat(regions.invoices().send(order)).isApplied().movedTo(SENT);
                        assertEquals(PACKED, order.getPacking());
                        assertThat(regions.packing().advance(order)).isApplied().requestedTransition(SHIP)
                                .hasEntityState(Order::getPacking, SHIPPED);
                    }
                }
            }
            """;

    // --- "Timers": the reservation, its operations and both variants' sets around the guide's blocks
    private static final String TIMER_FIXTURES = """
            public enum ReservationState { HELD, CONFIRMED, EXPIRED }
            public enum ReservationTransition { CONFIRM, EXTEND, EXPIRE }
            public enum ReservationRefusal implements RejectionReason {
                CONFIRM_OR_EXTEND("confirm or extend the reservation"),
                CONFIRM_EXTEND_OR_EXPIRE("confirm, extend or expire the reservation"),
                NOT_EXPIRED("the reservation has not expired yet");

                private final String text;

                ReservationRefusal(String text) { this.text = text; }

                @Override
                public String text() { return text; }
            }
            public final class Reservation {
                @GraphProperty
                private final String id;

                @GraphProperty
                private ReservationState state = ReservationState.HELD;

                private Instant expiresAt;

                public Reservation(String id, Instant expiresAt) {
                    this.id = id;
                    this.expiresAt = expiresAt;
                }

                public String getId() { return id; }
                public ReservationState getState() { return state; }
                public void setState(ReservationState state) { this.state = state; }
                public Instant getExpiresAt() { return expiresAt; }
                public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
            }
            public final class ReservationActions {
                private ReservationActions() { }

                // EXTEND keeps the reservation fifteen minutes longer
                @GraphAction
                public static ActionOutcome extend(
                        TransitionContext<Reservation, ReservationState, ReservationTransition> ctx) {
                    Reservation reservation = ctx.entity();
                    reservation.setExpiresAt(reservation.getExpiresAt().plus(Duration.ofMinutes(15)));
                    return ActionOutcome.ok();
                }
            }
            // the automatic variant, which the guide describes in prose: the scheduler calls advance
            @GenerateGraphApi(reasons = ReservationRefusal.class)
            @TimedReservationsGraph.Definition(
                initial = HELD,
                terminals = {CONFIRMED, EXPIRED},
                allowsCycle = HELD,
                state = ReservationRefs.State.class,
                id = ReservationRefs.Id.class)
            @TimedReservationsGraph.StatePolicy(state = HELD, otherwise = ReservationRefusal.CONFIRM_OR_EXTEND)
            @TimedReservationsGraph.Transition(id = EXPIRE, from = HELD, to = EXPIRED, automatic = true,
                guards = ReservationGuardsRefs.Expired.class)
            public interface TimedReservations extends Machine<Reservation, ReservationState, ReservationTransition> {
                @TimedReservationsGraph.Transition(id = CONFIRM, from = HELD, to = CONFIRMED)
                Outcome<Reservation, ReservationState, ReservationTransition> confirm(Reservation reservation);

                @TimedReservationsGraph.Transition(id = EXTEND, from = HELD, to = HELD,
                    action = ReservationActionsRefs.Extend.class)
                Outcome<Reservation, ReservationState, ReservationTransition> extend(Reservation reservation);
            }
            @StateGraphs
            public interface ReservationMachines extends Machines {
                Reservations reservations();
            }
            @StateGraphs
            public interface TimedReservationMachines extends Machines {
                TimedReservations reservations();
            }
            """;

    /** The facade that the timer section's operation block goes into, up to that block. */
    private static final String RESERVATIONS_HEAD = """
            @GenerateGraphApi(reasons = ReservationRefusal.class)
            @ReservationsGraph.Definition(
                initial = HELD,
                terminals = {CONFIRMED, EXPIRED},
                allowsCycle = HELD,
                state = ReservationRefs.State.class,
                id = ReservationRefs.Id.class)
            @ReservationsGraph.StatePolicy(state = HELD, otherwise = ReservationRefusal.CONFIRM_EXTEND_OR_EXPIRE)
            public interface Reservations extends Machine<Reservation, ReservationState, ReservationTransition> {
                @ReservationsGraph.Transition(id = CONFIRM, from = HELD, to = CONFIRMED)
                Outcome<Reservation, ReservationState, ReservationTransition> confirm(Reservation reservation);

                @ReservationsGraph.Transition(id = EXTEND, from = HELD, to = HELD,
                    action = ReservationActionsRefs.Extend.class)
                Outcome<Reservation, ReservationState, ReservationTransition> extend(Reservation reservation);

            """;

    /** The method that the timer section's scheduler statements go into, which this test compiles but never calls. */
    private static final String SCHEDULING_HEAD = """
            public final class Scheduling {
                private Scheduling() { }

                public static void schedule(Reservations reservations, Reservation reservation) {
            """;

    private static final String TIMER_TEST = """
            class ReservationTimerTest {
                private static final Instant HELD_AT = Instant.parse("2026-11-07T10:00:00Z");
                private final AtomicReference<Instant> now = new AtomicReference<>(HELD_AT);
                private final ReservationGuards guards = new ReservationGuards(now::get);
                private final ReservationMachines machines = ReservationMachinesRuntime.builder(guards).build();
                private final TimedReservationMachines timed = TimedReservationMachinesRuntime.builder(guards).build();
                private final Reservations reservations = machines.reservations();

                @AfterEach
                void close() {
                    machines.close();
                    timed.close();
                }

                private static Reservation heldFifteenMinutes(String id) {
                    return new Reservation(id, HELD_AT.plus(Duration.ofMinutes(15)));
                }

                @Test
                void theScheduledCallIsRefusedBeforeTheDeadline() {
                    Reservation reservation = heldFifteenMinutes("R1");
                    now.set(HELD_AT.plus(Duration.ofMinutes(14)));
                    assertThat(reservations.expire(reservation)).isRejected()
                            .isRejectedByGuardNamed(new GuardName("expired"))
                            .hasReason(ReservationRefusal.NOT_EXPIRED);
                    assertEquals(HELD, reservation.getState());
                }

                @Test
                void nothingFiresUntilTheScheduledCall() {
                    Reservation reservation = heldFifteenMinutes("R2");
                    now.set(HELD_AT.plus(Duration.ofMinutes(16)));
                    // asking the machine to go on does not expire it: EXPIRE is no automatic edge here
                    assertThat(reservations.advance(reservation)).isIgnored()
                            .hasReason(IgnoreReason.NO_AUTOMATIC_TRANSITION);
                    assertEquals(HELD, reservation.getState());
                    assertThat(reservations.expire(reservation)).isApplied().movedTo(EXPIRED);
                }

                @Test
                void aStaleCallIsRefusedByTheStateOrByTheGuard() {
                    Reservation confirmed = heldFifteenMinutes("R3");
                    reservations.confirm(confirmed);
                    Reservation extended = heldFifteenMinutes("R4");
                    reservations.extend(extended);
                    now.set(HELD_AT.plus(Duration.ofMinutes(16)));
                    assertThat(reservations.expire(confirmed)).isRejected().hasNoTransition();
                    assertThat(reservations.expire(extended)).isRejected()
                            .isRejectedByGuardNamed(new GuardName("expired"));
                }

                @Test
                void theAutomaticVariantReportsABlockOnAnArrivalBeforeTheDeadline() {
                    Reservation reservation = heldFifteenMinutes("R5");
                    assertThat(timed.reservations().extend(reservation)).isApplied().movedTo(HELD).automaticBlock()
                            .hasReason(IgnoreReason.NO_CANDIDATE_ADMITTED).rejections().single()
                            .transition(EXPIRE).isRejectedByGuardNamed(new GuardName("expired"));
                    now.set(HELD_AT.plus(Duration.ofMinutes(31)));
                    // a commit of another reservation runs no chain for this one
                    timed.reservations().confirm(heldFifteenMinutes("R6"));
                    assertEquals(HELD, reservation.getState());
                    assertThat(timed.reservations().advance(reservation)).isApplied().requestedTransition(EXPIRE)
                            .hasEntityState(Reservation::getState, EXPIRED);
                }
            }
            """;

    // --- "Deferred events": the order, its enums and its set around the guide's blocks
    private static final String DEFERRED_FIXTURES = """
            public enum OrderStatus { NEW, PROCESSING, READY, SHIPPED, CANCELLED }
            public enum OrderTransition { START, CANCEL, FINISH, SHIP, CANCEL_WHEN_READY }
            public enum OrderRefusal implements RejectionReason {
                START_OR_CANCEL("start or cancel the order"),
                IN_PROCESS("the order is being processed"),
                SHIP_OR_CANCEL("ship or cancel the order"),
                NO_CANCELLATION("no cancellation is pending");

                private final String text;

                OrderRefusal(String text) { this.text = text; }

                @Override
                public String text() { return text; }
            }
            public final class Order {
                @GraphProperty
                private final String id;

                @GraphProperty
                private OrderStatus status = OrderStatus.NEW;

                private boolean cancellationRequested;

                public Order(String id) {
                    this.id = id;
                }

                public String getId() { return id; }
                public OrderStatus getStatus() { return status; }
                public void setStatus(OrderStatus status) { this.status = status; }
                public boolean isCancellationRequested() { return cancellationRequested; }
                public void requestCancellation() { cancellationRequested = true; }
            }
            @StateGraphs
            public interface OrderMachines extends Machines {
                Orders orders();
            }
            """;

    /** The annotations of the facade before the deferred section's annotation block. */
    private static final String ORDERS_HEAD = """
            @GenerateGraphApi(reasons = OrderRefusal.class)
            @OrdersGraph.Definition(
                initial = NEW,
                terminals = {SHIPPED, CANCELLED},
                state = OrderRefs.Status.class,
                id = OrderRefs.Id.class)
            @OrdersGraph.StatePolicy(state = NEW, otherwise = OrderRefusal.START_OR_CANCEL)
            @OrdersGraph.StatePolicy(state = PROCESSING, otherwise = OrderRefusal.IN_PROCESS)
            @OrdersGraph.StatePolicy(state = READY, otherwise = OrderRefusal.SHIP_OR_CANCEL)
            """;

    /** The facade after the deferred section's annotation block. */
    private static final String ORDERS_BODY = """
            public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                @OrdersGraph.Transition(id = START, from = NEW, to = PROCESSING)
                Outcome<Order, OrderStatus, OrderTransition> start(Order order);

                @OrdersGraph.Transition(id = CANCEL, from = {NEW, READY}, to = CANCELLED)
                Outcome<Order, OrderStatus, OrderTransition> cancel(Order order);

                @OrdersGraph.Transition(id = FINISH, from = PROCESSING, to = READY)
                Outcome<Order, OrderStatus, OrderTransition> finish(Order order);

                @OrdersGraph.Transition(id = SHIP, from = READY, to = SHIPPED)
                Outcome<Order, OrderStatus, OrderTransition> ship(Order order);
            }
            """;

    /** The method that the deferred section's application statements go into. */
    private static final String CANCELLATIONS_HEAD = """
            public final class Cancellations {
                private Cancellations() { }

                public static void cancel(Orders orders, Order order) {
            """;

    private static final String DEFERRED_TEST = """
            class DeferredCancellationTest {
                private final OrderMachines machines = OrderMachinesRuntime.builder().build();
                private final Orders orders = machines.orders();

                @AfterEach
                void close() {
                    machines.close();
                }

                @Test
                void aCancellationRefusedWhileProcessingRunsOnTheArrivalInReady() {
                    Order order = new Order("O1");
                    orders.start(order);
                    Cancellations.cancel(orders, order);
                    assertTrue(order.isCancellationRequested());
                    assertEquals(PROCESSING, order.getStatus());
                    assertThat(orders.finish(order)).isApplied().movedTo(READY)
                            .hasEntityState(Order::getStatus, CANCELLED)
                            .automaticSteps().forEntity(OrdersRuntime.KEY, order).single()
                            .isDone().outcome().isApplied().requestedTransition(CANCEL_WHEN_READY);
                }

                @Test
                void anArrivalWithNoRequestReportsABlock() {
                    Order order = new Order("O2");
                    orders.start(order);
                    assertThat(orders.finish(order)).isApplied().movedTo(READY).automaticBlock()
                            .hasReason(IgnoreReason.NO_CANDIDATE_ADMITTED).rejections().single()
                            .transition(CANCEL_WHEN_READY)
                            .isRejectedByGuardNamed(new GuardName("cancellationRequested"))
                            .hasReason(OrderRefusal.NO_CANCELLATION);
                    assertEquals(READY, order.getStatus());
                }

                @Test
                void aRequestRecordedInReadyWaitsForAdvanceWhoseOutcomeIsTheAttempt() {
                    Order order = new Order("O3");
                    orders.start(order);
                    orders.finish(order);
                    order.requestCancellation();
                    assertEquals(READY, order.getStatus());
                    assertThat(orders.advance(order)).isApplied().requestedTransition(CANCEL_WHEN_READY)
                            .hasEntityState(Order::getStatus, CANCELLED).automaticSteps().isEmpty();
                }
            }
            """;

    /** The patterns, each with its package, what this test declares around the blocks, and the JUnit test it adds. */
    @RequiredArgsConstructor
    private enum Example {

        LIFECYCLE("lifecycle", LIFECYCLE_FIXTURES, LIFECYCLE_TEST),
        WIZARD("wizard", WIZARD_FIXTURES, WIZARD_TEST),
        RESTORE("restore", RESTORE_FIXTURES, RESTORE_TEST),
        REGIONS("regions", REGION_FIXTURES, REGION_TEST),
        TIMERS("timers", TIMER_FIXTURES, TIMER_TEST),
        DEFERRED("deferred", DEFERRED_FIXTURES, DEFERRED_TEST);

        private final String packageName;
        private final String fixtures;
        private final String test;
    }

    @TempDir
    static Path project;

    /** The class files of the types that hold the guide's blocks, relative to the project's main classes. */
    private static final List<Path> BLOCK_CLASSES = new ArrayList<>();
    /** The project's JUnit test classes, by fully qualified name, and the names of their test methods. */
    private static final Map<ClassName, List<String>> TESTS = new LinkedHashMap<>();
    private static Path transcript;
    private static int exitValue;

    @BeforeAll
    static void buildThePatternsAndRunTheirTests() throws IOException, InterruptedException {
        List<String> patterns = GuidePage.MIGRATION_PATTERNS.lines();
        for (Section section : SECTIONS) {
            assertBlockCount(patterns, section.heading(), section.blocks());
        }
        guideProject().writeBuildScripts();
        write(Example.LIFECYCLE, blockAfter(patterns, ENTRY_EXIT, 1));
        write(Example.WIZARD, blockAfter(patterns, RESUME, 1) + blockAfter(patterns, RESUME, 2));
        write(Example.RESTORE, blockAfter(patterns, RESTORE, 1));
        write(Example.REGIONS, blockAfter(patterns, REGIONS, 1) + blockAfter(patterns, REGIONS, 2));
        write(Example.TIMERS, timerBlocks(patterns));
        write(Example.DEFERRED, deferredBlocks(patterns));
        runGradle();
    }

    @Test
    void everyJavaBlockIsCompiled() throws IOException {
        int onThePages = MarkdownPage.allBlocks(GuidePage.MIGRATE_FROM_ANOTHER_LIBRARY.lines(), Language.JAVA).size()
                + MarkdownPage.allBlocks(GuidePage.MIGRATION_PATTERNS.lines(), Language.JAVA).size();
        int built = SECTIONS.stream().mapToInt(Section::blocks).sum();
        assertEquals(MIGRATION_BLOCKS, onThePages, "the migration pages hold " + onThePages
                + " java blocks; this test builds exactly " + MIGRATION_BLOCKS + ": update it to match the pages");
        assertEquals(MIGRATION_BLOCKS, built, "the sections this test builds hold " + built + " java blocks");
    }

    @Test
    void everyJavaBlockCompiles() throws IOException {
        String output = Files.readString(transcript, UTF_8);
        Path classes = project.resolve("build/classes/java/main");
        assertFalse(BLOCK_CLASSES.isEmpty(), "no type of the guide's blocks was written");
        for (Path type : BLOCK_CLASSES) {
            assertTrue(Files.isRegularFile(classes.resolve(type)),
                    "the guide's block that declares " + type + " did not compile:\n" + output);
        }
    }

    @Test
    void eachPatternBehavesAsTheGuideSays() throws Exception {
        String output = Files.readString(transcript, UTF_8);
        assertTrue(output.lines().anyMatch((String line) -> line.startsWith("> Task :test")), output);
        for (Map.Entry<ClassName, List<String>> suite : TESTS.entrySet()) {
            assertSuitePassed(suite.getKey(), suite.getValue());
        }
        assertEquals(0, exitValue, output);
    }

    /** The timer section's guard host, its operation inside its facade, and its scheduler statements in a method. */
    private static String timerBlocks(List<String> patterns) {
        return blockAfter(patterns, TIMERS, 1)
                + RESERVATIONS_HEAD + blockAfter(patterns, TIMERS, 2).indent(4) + "}\n"
                + SCHEDULING_HEAD + blockAfter(patterns, TIMERS, 3).indent(8) + "    }\n}\n";
    }

    /** The deferred section's annotation on its facade, its guard host, and its application statements in a method. */
    private static String deferredBlocks(List<String> patterns) {
        return ORDERS_HEAD + blockAfter(patterns, DEFERRED, 1) + ORDERS_BODY
                + blockAfter(patterns, DEFERRED, 2)
                + CANCELLATIONS_HEAD + blockAfter(patterns, DEFERRED, 3).indent(8) + "    }\n}\n";
    }

    /**
     * Writes the package of {@code example}: each top-level type of the fixtures and the blocks to a main source file, and
     * each one of the test to a test source file. Records the types the blocks declare and the test's methods.
     */
    private static void write(Example example, String blocks) throws IOException {
        String name = example.packageName;
        Map<ClassName, String> main = topLevelTypes(example.fixtures + blocks);
        List<ClassName> enums = main.entrySet().stream()
                .filter((Map.Entry<ClassName, String> type) -> type.getValue().contains("public enum "))
                .map(Map.Entry::getKey)
                .toList();
        writeFiles(project.resolve("src/main/java/" + BASE + name), example, enums, IMPORTS, main);
        Map<ClassName, String> tests = topLevelTypes(example.test);
        writeFiles(project.resolve("src/test/java/" + BASE + name), example, enums, TEST_IMPORTS + IMPORTS, tests);
        topLevelTypes(blocks).keySet().forEach((ClassName type) ->
                BLOCK_CLASSES.add(Path.of(BASE, name, type + JavaFileObject.Kind.CLASS.extension)));
        tests.forEach((ClassName type, String source) -> {
            List<String> methods = TEST_METHOD.matcher(source).results()
                    .map((MatchResult method) -> method.group(1))
                    .toList();
            if (!methods.isEmpty()) {
                TESTS.put(new ClassName("com.example.migration." + name + "." + type), methods);
            }
        });
    }

    /** Writes each type to its own file, after the package and static imports of the other enums' constants. */
    private static void writeFiles(Path directory, Example example, List<ClassName> enums, String imports,
            Map<ClassName, String> types) throws IOException {
        String name = example.packageName;
        Files.createDirectories(directory);
        for (Map.Entry<ClassName, String> type : types.entrySet()) {
            StringBuilder source = new StringBuilder("package com.example.migration." + name + ";\n\n");
            for (ClassName constants : enums) {
                if (!constants.equals(type.getKey())) {
                    source.append("import static com.example.migration.").append(name).append('.')
                            .append(constants).append(".*;\n");
                }
            }
            source.append('\n').append(imports).append('\n').append(type.getValue());
            type.getKey().write(directory, source);
        }
    }

    /**
     * Splits Java source written in the guide's formatting into its top-level types, in order, by name. A type ends at
     * a line that is a lone closing brace, the only kind a top-level type closes with, or at a one-line enum. Fails on
     * source left after the last type.
     */
    private static Map<ClassName, String> topLevelTypes(String source) {
        Map<ClassName, String> types = new LinkedHashMap<>();
        StringBuilder current = new StringBuilder();
        for (String line : source.lines().toList()) {
            current.append(line).append('\n');
            if (line.equals("}") || ONE_LINE_ENUM.matcher(line).matches()) {
                Matcher type = TYPE.matcher(current);
                assertTrue(type.find(), "no type declaration in:\n" + current);
                types.put(new ClassName(type.group(1)), current.toString());
                current.setLength(0);
            }
        }
        assertTrue(current.toString().isBlank(), "source after the last type:\n" + current);
        return types;
    }

    private static GuideProject guideProject() {
        return new GuideProject(project);
    }

    /** Runs the project's {@code test} task and keeps its exit value; the transcript is kept in the project. */
    private static void runGradle() throws IOException, InterruptedException {
        transcript = guideProject().transcript();
        Process process = guideProject().start(GradleTask.TEST);
        Optional<Throwable> originalFailure = Optional.empty();
        try {
            if (!process.waitFor(5, TimeUnit.MINUTES)) {
                fail("the migration patterns' build timed out; transcript: " + transcript);
            }
            exitValue = process.exitValue();
        } catch (InterruptedException | RuntimeException | Error failure) {
            originalFailure = Optional.of(failure);
            throw failure;
        } finally {
            ChildProcesses.reap(process, originalFailure,
                    "the migration patterns' build remained alive; transcript: " + transcript);
        }
    }

    /**
     * Fails unless the JUnit report of {@code suite} lists exactly {@code methods}, each one passed; a failure quotes
     * the messages of the report's failed tests.
     */
    private static void assertSuitePassed(ClassName suite, List<String> methods) throws Exception {
        Path file = project.resolve("build/test-results/test/TEST-" + suite + ".xml");
        assertTrue(Files.isRegularFile(file), "no JUnit report for " + suite + ": " + file);
        JUnitReport report = JUnitReport.read(file);
        assertEquals(String.valueOf(methods.size()), report.tests(), "tests run in " + file);
        report.assertAllPassed(suite + report.failureMessages());
        TreeSet<String> ran = new TreeSet<>();
        for (Element test : report.testCases()) {
            ran.add(JUnitReport.name(test).replace("()", ""));
        }
        assertEquals(new TreeSet<>(methods), ran, "the test methods of " + suite);
    }

    /** Fails unless the section under {@code heading} holds exactly {@code expected} java blocks. */
    private static void assertBlockCount(List<String> page, String heading, int expected) {
        MarkdownPage.assertJavaBlocks(page, heading, expected, MarkdownPage.Title.PATTERNS_PAGE);
    }

    /**
     * Returns the {@code n}th java block after {@code heading} and before the next heading of its level or higher.
     * Headings are matched outside code fences only. Fails when the block is missing or blank.
     */
    private static String blockAfter(List<String> page, String heading, int n) {
        return MarkdownPage.javaBlock(page, heading, n, MarkdownPage.Title.PATTERNS_PAGE);
    }
}
