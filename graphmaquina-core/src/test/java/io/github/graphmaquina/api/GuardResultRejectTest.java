package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.CallbackNames.GUARD;
import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.SharedTexts.BLANK_REASON;
import static io.github.graphmaquina.fixtures.SharedTexts.BOOM;
import static io.github.graphmaquina.fixtures.SharedTexts.ENTITY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.error.InvalidGraphException.Problem;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Keys;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.name.StateName;
import java.time.DayOfWeek;
import java.time.Month;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What a refusal may be given with, checked where the reason enters: in the result of a guard, in the policy of a state
 * and when a graph is built. A reason is a constant of an enum, and neither its text nor that of a detail is null or
 * blank; what a text throws reaches the caller as it is. A detail names its reason, and only a guard's refusal carries
 * one.
 */
class GuardResultRejectTest {

    /** Reasons whose texts are what an enum may answer and what it may not. */
    @RequiredArgsConstructor
    private enum Given implements RejectionReason {
        WORDED(() -> "a reason with words"),
        OTHER(() -> "another reason"),
        NULL_TEXT(() -> null),
        BLANK_TEXT(() -> " "),
        THROWS(() -> {
            throw new IllegalStateException(BOOM);
        });

        private final Supplier<String> words;

        @Override
        public String text() {
            return words.get();
        }
    }

    /** A detail that names {@code reason} and answers what {@code words} does. */
    private record Detail(Given reason, Supplier<String> words) implements RejectionDetail<Given> {
        @Override
        public String text() {
            return words.get();
        }
    }

    /** A reason that is no constant of an enum. */
    private record Sentence(String text) implements RejectionReason { }

    private static final Detail DETAIL = new Detail(Given.WORDED, () -> "a detail with words");

    /** The reasons that answer no text: null, and a blank one. */
    static Set<Given> wordless() {
        return EnumSet.of(Given.NULL_TEXT, Given.BLANK_TEXT);
    }

    private static IllegalArgumentException refused(Supplier<Object> given) {
        return assertThrows(IllegalArgumentException.class, given::get);
    }

    private static StatePolicy<DayOfWeek, Month> monday(RejectionReason otherwise,
                                                        Map<Month, RejectionReason> reasons) {
        return new StatePolicy<>(DayOfWeek.MONDAY, otherwise, reasons);
    }

    @Test
    void aReasonIsGivenAloneOrWithTheDetailThatNamesIt() {
        assertEquals(new GuardResult.Reject(Given.WORDED, Optional.empty()), GuardResult.reject(Given.WORDED));
        assertEquals(new GuardResult.Reject(Given.WORDED, Optional.of(DETAIL)), GuardResult.reject(DETAIL));
    }

    private static String refusedNull(Supplier<GuardResult> given) {
        return assertThrows(NullPointerException.class, given::get).getMessage();
    }

    @Test
    void aNullIsRefusedByTheNameOfItsParameter() {
        assertEquals("reason is marked non-null but is null", refusedNull(() -> GuardResult.reject((Given) null)));
        assertEquals("detail is marked non-null but is null", refusedNull(() -> GuardResult.reject((Detail) null)));
    }

    @Test
    void aDetailThatNamesNoReasonIsRefused() {
        Detail unnamed = new Detail(null, () -> "a detail without its reason");
        for (Supplier<GuardResult> given : List.<Supplier<GuardResult>>of(() -> GuardResult.reject(unnamed),
                () -> new GuardResult.Reject(Given.WORDED, Optional.of(unnamed)))) {
            NullPointerException error = assertThrows(NullPointerException.class, given::get);
            assertTrue(error.getMessage().contains("reason"), error.getMessage());
        }
    }

    /**
     * The library's own is one of them, which a guard reads from the refusal of another machine's check: its message
     * says so and does not name its class, which is no part of the API.
     */
    @Test
    void aReasonThatIsNoEnumConstantIsRefused() {
        Sentence sentence = new Sentence("a reason of no enum");
        assertEquals("a guard rejects with an enum constant, not with a " + Sentence.class.getName(),
                refused(() -> new GuardResult.Reject(sentence, Optional.empty())).getMessage());
        EngineReason worded = EngineReason.terminal(StateName.of(DayOfWeek.MONDAY));
        assertEquals("the library worded this reason, and a guard rejects with an enum constant: give one of your own",
                refused(() -> new GuardResult.Reject(worded, Optional.empty())).getMessage());
    }

    @Test
    void aDetailThatNamesAnotherConstantIsRefused() {
        assertEquals("the detail of a rejection must name its reason",
                refused(() -> new GuardResult.Reject(Given.WORDED,
                        Optional.of(new Detail(Given.OTHER, DETAIL.words())))).getMessage());
    }

    @ParameterizedTest
    @MethodSource("wordless")
    void aReasonWithoutATextIsRefused(Given wordless) {
        assertEquals(BLANK_REASON, refused(() -> GuardResult.reject(wordless)).getMessage());
    }

    @ParameterizedTest
    @MethodSource("wordless")
    void aDetailWithoutATextIsRefused(Given wordless) {
        Detail detail = new Detail(Given.WORDED, wordless.words);
        assertEquals(BLANK_REASON, refused(() -> GuardResult.reject(detail)).getMessage());
    }

    /** The detail has words, and yet the text of the constant is refused: a caller may read it from the refusal. */
    @ParameterizedTest
    @MethodSource("wordless")
    void aReasonWithoutATextIsRefusedUnderADetailWithWords(Given wordless) {
        Detail detail = new Detail(wordless, DETAIL.words());
        assertEquals(BLANK_REASON, refused(() -> GuardResult.reject(detail)).getMessage());
    }

    @Test
    void whatATextThrowsPropagates() {
        Detail throwing = new Detail(Given.WORDED, Given.THROWS.words);
        Detail ofAThrowingReason = new Detail(Given.THROWS, DETAIL.words());
        for (Supplier<Object> given : List.<Supplier<Object>>of(() -> GuardResult.reject(Given.THROWS),
                () -> GuardResult.reject(throwing), () -> GuardResult.reject(ofAThrowingReason),
                () -> monday(Given.THROWS, Map.of()),
                () -> monday(Given.WORDED, Map.of(Month.JANUARY, Given.THROWS)))) {
            assertEquals(BOOM, assertThrows(IllegalStateException.class, given::get).getMessage());
        }
    }

    @Test
    void aPolicyRefusesAReasonThatIsNoEnumConstant() {
        Sentence sentence = new Sentence("a policy of no enum");
        String message = "a policy gives an enum constant as its reason, not a " + Sentence.class.getName();
        assertEquals(message, refused(() -> monday(sentence, Map.of())).getMessage());
        assertEquals(message, refused(() -> monday(Given.WORDED, Map.of(Month.JANUARY, sentence))).getMessage());
    }

    @ParameterizedTest
    @MethodSource("wordless")
    void aPolicyRefusesAReasonWithoutAText(Given wordless) {
        assertEquals("the policy of MONDAY has a blank reason",
                refused(() -> monday(wordless, Map.of())).getMessage());
        assertEquals("the policy of MONDAY has a blank reason",
                refused(() -> monday(Given.WORDED, Map.of(Month.JANUARY, wordless))).getMessage());
    }

    static Set<RejectionKind> kindsWithoutADetail() {
        return EnumSet.complementOf(EnumSet.of(RejectionKind.GUARD));
    }

    @ParameterizedTest
    @MethodSource("kindsWithoutADetail")
    void onlyTheRefusalOfAGuardCarriesADetail(RejectionKind kind) {
        String message = "a " + kind + " rejection carries no detail";
        assertEquals(message, refused(() -> new Outcome.Rejected<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                Given.WORDED, Optional.of(DETAIL), kind, Optional.empty(), FlowView.empty())).getMessage());
        assertEquals(message, refused(() -> new Eligibility.Ineligible<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                Given.WORDED, Optional.of(DETAIL), kind, Optional.empty())).getMessage());
    }

    @Test
    void theRefusalOfAGuardCarriesItsDetail() {
        assertEquals(Optional.of(DETAIL), new Outcome.Rejected<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                Given.WORDED, Optional.of(DETAIL), RejectionKind.GUARD, Optional.of(GUARD), FlowView.empty())
                .detail(Detail.class));
        assertEquals(Optional.of(DETAIL), new Eligibility.Ineligible<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                Given.WORDED, Optional.of(DETAIL), RejectionKind.GUARD, Optional.of(GUARD)).detail(Detail.class));
    }

    /** The doc machine, whose drafts are refused with {@code otherwise}. */
    private static GraphBuilder<Doc, DocStatus, DocTransition> refusingDrafts(Given otherwise) {
        return withEdges(StateGraph.define(Keys.DOCS).initial(DocStatus.DRAFT).terminal(DocStatus.ARCHIVED)
                .statePolicy(DocStatus.DRAFT, otherwise)
                .statePolicy(DocStatus.REVIEW, Given.WORDED)
                .statePolicy(DocStatus.PUBLISHED, Given.WORDED));
    }

    /** The doc machine, whose drafts are refused a publication with {@code reason}. */
    private static GraphBuilder<Doc, DocStatus, DocTransition> refusingPublication(Given reason) {
        return withEdges(docStates().reject(DocStatus.DRAFT, DocTransition.PUBLISH, reason));
    }

    private static GraphBuilder<Doc, DocStatus, DocTransition> withEdges(
            GraphBuilder<Doc, DocStatus, DocTransition> states) {
        return states.transition(DocTransition.SUBMIT, DocStatus.DRAFT, DocStatus.REVIEW).endTransition()
                .transition(DocTransition.PUBLISH, DocStatus.REVIEW, DocStatus.PUBLISHED).endTransition()
                .transition(DocTransition.ARCHIVE, DocStatus.PUBLISHED, DocStatus.ARCHIVED).endTransition();
    }

    private static List<Problem> problems(GraphBuilder<Doc, DocStatus, DocTransition> graph) {
        return assertThrows(InvalidGraphException.class, graph::build).problems();
    }

    @ParameterizedTest
    @MethodSource("wordless")
    void aGraphReportsAReasonWithoutAText(Given wordless) {
        assertEquals(List.of(new Problem(DiagnosticCode.SG103, "the policy of DRAFT has a blank reason")),
                problems(refusingDrafts(wordless)));
        assertEquals(List.of(new Problem(DiagnosticCode.SG103, "the rejection of PUBLISH in DRAFT has a blank reason")),
                problems(refusingPublication(wordless)));
    }

    /** By state and then by identifier, the policy of a state first; the graph declares them in another order. */
    @Test
    void reasonsWithoutATextAreReportedInTheOrderOfTheEnums() {
        assertEquals(List.of(new Problem(DiagnosticCode.SG103, "the policy of DRAFT has a blank reason"),
                        new Problem(DiagnosticCode.SG103, "the rejection of PUBLISH in DRAFT has a blank reason"),
                        new Problem(DiagnosticCode.SG103, "the rejection of ARCHIVE in DRAFT has a blank reason"),
                        new Problem(DiagnosticCode.SG103, "the policy of REVIEW has a blank reason")),
                problems(withEdges(StateGraph.define(Keys.DOCS).initial(DocStatus.DRAFT).terminal(DocStatus.ARCHIVED)
                        .statePolicy(DocStatus.PUBLISHED, Given.WORDED)
                        .statePolicy(DocStatus.REVIEW, Given.BLANK_TEXT)
                        .reject(DocStatus.DRAFT, DocTransition.ARCHIVE, Given.BLANK_TEXT)
                        .reject(DocStatus.DRAFT, DocTransition.PUBLISH, Given.BLANK_TEXT)
                        .statePolicy(DocStatus.DRAFT, Given.BLANK_TEXT))));
    }

    @ParameterizedTest
    @MethodSource("wordless")
    void aRejectionWithoutATextIsReportedInAStateWithoutAPolicy(Given wordless) {
        assertEquals(List.of(
                        new Problem(DiagnosticCode.SG103, "the rejection of PUBLISH in DRAFT has a blank reason"),
                        new Problem(DiagnosticCode.SG701, "DRAFT declares no rejection policy")),
                problems(withEdges(StateGraph.define(Keys.DOCS).initial(DocStatus.DRAFT).terminal(DocStatus.ARCHIVED)
                        .statePolicy(DocStatus.REVIEW, Given.WORDED)
                        .statePolicy(DocStatus.PUBLISHED, Given.WORDED)
                        .reject(DocStatus.DRAFT, DocTransition.PUBLISH, wordless))));
    }

    /** The texts are read once the graph has no other problem so far, such as a second policy of a state. */
    @Test
    void aGraphWithAnEarlierProblemReportsThatOneAlone() {
        GraphBuilder<Doc, DocStatus, DocTransition> graph =
                refusingDrafts(Given.BLANK_TEXT).statePolicy(DocStatus.DRAFT, Given.WORDED);
        assertEquals(List.of(DiagnosticCode.SG102),
                assertThrows(InvalidGraphException.class, graph::build).codes());
    }

    @Test
    void whatATextThrowsPropagatesFromTheBuildOfAGraph() {
        for (GraphBuilder<Doc, DocStatus, DocTransition> graph : List.of(refusingDrafts(Given.THROWS),
                refusingPublication(Given.THROWS))) {
            assertEquals(BOOM, assertThrows(IllegalStateException.class, graph::build).getMessage());
        }
    }
}
