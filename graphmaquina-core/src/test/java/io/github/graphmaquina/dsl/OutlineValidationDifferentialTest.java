package io.github.graphmaquina.dsl;

import static io.github.graphmaquina.dsl.OutlineParts.action;
import static io.github.graphmaquina.dsl.OutlineParts.move;
import static io.github.graphmaquina.dsl.OutlineParts.recovering;
import static io.github.graphmaquina.fixtures.DocNames.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocNames.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocNames.DISCARD;
import static io.github.graphmaquina.fixtures.DocNames.DRAFT;
import static io.github.graphmaquina.fixtures.DocNames.PUBLISH;
import static io.github.graphmaquina.fixtures.DocNames.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocNames.RETOUCH;
import static io.github.graphmaquina.fixtures.DocNames.REVIEW;
import static io.github.graphmaquina.fixtures.DocNames.SEND_BACK;
import static io.github.graphmaquina.fixtures.DocNames.SUBMIT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Validation may become cheaper but not different: every outline of the corpus must still answer the very
 * list of problems {@link BaselineOutlineValidator} answers, message by message and in the same order.
 *
 * <p>The corpus enumerates the bitmask of the nine edges three states admit, crossed with the three shapes a
 * cycle permission takes, with and without a terminal state, and with no policy, one per state, or one per
 * state that also rejects identifiers. The declared fixtures that follow carry what the enumeration cannot
 * express: duplicate keys, blank reasons, recoveries that are their own key, absent or without an action, recovery
 * transitions on two edges that share a key, a watch on a terminal state, a watch on an identifier that leaves
 * nowhere, and the fixtures of {@link MachineOutlineValidatorTest}, large circulants included, except the five whose
 * names hold a slash: the frozen validator keys an edge by its printed form and answers those differently from the
 * live one.
 *
 * <p>No outline of the corpus declares an automatic edge, an automatic order or a continuing route, so the rules of
 * {@link AutomaticRules} and {@link ContinuationRules} never fire here and the frozen validator needs none of them:
 * those rules have their own tests in {@link AutomaticValidationTest}, {@link AutomaticSubmachineValidationTest}
 * and {@link MachineOutlineValidatorTest}.
 */
class OutlineValidationDifferentialTest {

    /**
     * Every code the frozen validator can report, which is every structural code but the five of the automatic
     * vocabulary; the corpus is worthless if it does not reach all of them.
     */
    private static final List<DiagnosticCode> EVERY_CODE = List.of(DiagnosticCode.SG102, DiagnosticCode.SG103,
            DiagnosticCode.SG202, DiagnosticCode.SG203, DiagnosticCode.SG204,
            DiagnosticCode.SG205, DiagnosticCode.SG301, DiagnosticCode.SG401,
            DiagnosticCode.SG402, DiagnosticCode.SG507, DiagnosticCode.SG701,
            DiagnosticCode.SG702);

    private static final String REASON = "reject";
    private static final StateName A = new StateName("A");
    private static final StateName B = new StateName("B");
    private static final StateName C = new StateName("C");
    private static final List<StateName> STATES = List.of(A, B, C);
    private static final List<TransitionName> CATALOG =
            IntStream.range(0, 9).mapToObj(OutlineValidationDifferentialTest::id).toList();
    private static final List<Set<StateName>> PERMISSIONS =
            List.of(Set.<StateName>of(), Set.of(A, B, C), Set.of(A));
    private static final List<Set<StateName>> TERMINALS = List.of(Set.<StateName>of(), Set.of(C));
    private static final List<PolicyOutline> PLAIN = declaredPolicies(false);
    private static final List<List<PolicyOutline>> POLICIES =
            List.of(List.<PolicyOutline>of(), PLAIN, declaredPolicies(true));
    private static final List<TransitionOutline> RING =
            List.of(move(A, id(1), B), move(B, id(5), C), move(C, id(6), A));
    private static final List<MachineOutline> CORPUS = corpus();

    @Test
    void theCorpusEnumeratesEveryGraphOfThreeStatesAndTheDeclaredFixtures() {
        assertEquals(512 * PERMISSIONS.size() * TERMINALS.size() * POLICIES.size() + 21, CORPUS.size());
    }

    @Test
    void theCorpusReachesEveryStructuralCode() {
        Set<DiagnosticCode> codes = new LinkedHashSet<>();
        for (MachineOutline outline : CORPUS) {
            for (InvalidGraphException.Problem problem : MachineOutlineValidator.validate(outline)) {
                codes.add(problem.code());
            }
        }
        assertEquals(EVERY_CODE, codes.stream().sorted().toList());
    }

    @Test
    void everyOutlineOfTheCorpusReportsWhatTheFrozenValidatorReports() {
        for (MachineOutline outline : CORPUS) {
            assertEquals(BaselineOutlineValidator.validate(outline),
                         MachineOutlineValidator.validate(outline),
                         outline.name().value());
        }
    }

    private static List<MachineOutline> corpus() {
        List<MachineOutline> corpus = new ArrayList<>();
        for (int mask = 0; mask < 512; mask++) {
            List<TransitionOutline> transitions = transitions(mask);
            for (Set<StateName> allowed : PERMISSIONS) {
                for (Set<StateName> terminals : TERMINALS) {
                    for (List<PolicyOutline> policies : POLICIES) {
                        corpus.add(outline(new MachineName("mask" + mask), terminals, allowed, transitions, policies,
                                List.of()));
                    }
                }
            }
        }
        corpus.addAll(declaredFixtures());
        corpus.addAll(fixturesOfTheValidatorTest());
        return List.copyOf(corpus);
    }

    /**
     * The identifier {@code E<edge>} of one of the nine edges three states admit, {@code E0..E8}: {@code Ek} runs from
     * {@code k / 3} to {@code k % 3}.
     */
    private static TransitionName id(int edge) {
        return new TransitionName("E" + edge);
    }

    private static List<TransitionOutline> transitions(int mask) {
        List<TransitionOutline> transitions = new ArrayList<>();
        for (int edge = 0; edge < 9; edge++) {
            if ((mask & (1 << edge)) != 0) {
                transitions.add(move(STATES.get(edge / 3), CATALOG.get(edge), STATES.get(edge % 3)));
            }
        }
        return List.copyOf(transitions);
    }

    /** One policy per state, whose reason is {@link #REASON}; the rejecting shape also names an identifier. */
    private static List<PolicyOutline> declaredPolicies(boolean rejecting) {
        List<PolicyOutline> policies = new ArrayList<>();
        for (StateName state : STATES) {
            Map<TransitionName, String> rejections = rejecting ? Map.of(id(0), REASON) : Map.of();
            policies.add(new PolicyOutline(state, REASON, rejections));
        }
        return List.copyOf(policies);
    }

    private static List<MachineOutline> declaredFixtures() {
        List<MachineOutline> outlines = new ArrayList<>();
        Set<StateName> everywhere = Set.of(A, B, C);
        outlines.add(outline(new MachineName("duplicate-key"), Set.of(), everywhere,
                List.of(move(A, id(1), B), move(A, id(1), C), move(A, id(2), C), move(A, id(2), B),
                        move(B, id(5), C), move(C, id(6), A)),
                PLAIN, List.of()));
        outlines.add(outline(new MachineName("edge-declared-twice"), Set.of(C), everywhere,
                List.of(move(A, id(1), B), move(B, id(5), C), move(C, id(6), A), move(C, id(6), A)),
                PLAIN, List.of()));
        outlines.add(outline(new MachineName("blank-reasons"), Set.of(), everywhere, RING,
                List.of(new PolicyOutline(A, " ", Map.of(id(1), " ")), new PolicyOutline(A, "twice", Map.of()),
                        new PolicyOutline(B, "", Map.of()), new PolicyOutline(C, REASON, Map.of(id(6), ""))),
                List.of()));
        outlines.add(outline(new MachineName("recoveries"), Set.of(), everywhere,
                List.of(action(A, id(1), B, Optional.of(id(1))), action(B, id(5), C, Optional.of(id(3))),
                        new TransitionOutline(C, id(6), A, TransitionKind.MOVE, Optional.of(id(2)))),
                PLAIN, List.of()));
        outlines.add(outline(new MachineName("recovery-that-exists"), Set.of(), everywhere,
                List.of(action(A, id(1), B, Optional.of(id(2))), move(A, id(2), C), move(B, id(5), C),
                        move(C, id(6), A)),
                PLAIN, List.of()));
        outlines.add(outline(new MachineName("watches"), Set.of(C), Set.of(A, B),
                List.of(move(A, id(1), B), move(B, id(3), A), move(B, id(5), C)), PLAIN,
                List.of(new WatchOutline(C, List.of(id(6))), new WatchOutline(B, List.of(id(5), id(7))))));
        outlines.add(outline(new MachineName("recoveries-of-a-duplicate-key"), Set.of(), everywhere,
                List.of(recovering(A, id(1), B, TransitionKind.ACTION, Optional.of(id(4)), id(3)),
                        recovering(A, id(1), C, TransitionKind.ACTION, Optional.empty(), id(0), id(3)),
                        move(B, id(5), C), move(C, id(6), A)),
                PLAIN, List.of()));
        return outlines;
    }

    /**
     * The outlines {@link MachineOutlineValidatorTest} asserts on, so the oracle covers them edge for edge, except the
     * five whose names hold a slash, which the frozen validator keys by their printed form and answers differently.
     */
    private static List<MachineOutline> fixturesOfTheValidatorTest() {
        List<MachineOutline> outlines = new ArrayList<>(declarationFixturesOfTheValidatorTest());
        outlines.addAll(recoveryFixturesOfTheValidatorTest());
        outlines.add(CirculantOutlines.of(500, 8, true));
        outlines.add(CirculantOutlines.of(500, 8, false));
        return outlines;
    }

    /** The fixtures of the validator test that declare policies, watches and {@code onFailure} routes. */
    private static List<MachineOutline> declarationFixturesOfTheValidatorTest() {
        List<MachineOutline> outlines = new ArrayList<>();
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW), action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(new MachineOutline(DocOutlines.MACHINE, DocOutlines.STATES, DocOutlines.CATALOG, DRAFT,
                Set.of(ARCHIVED, PUBLISHED), Set.of(ARCHIVED),
                List.of(move(DRAFT, SUBMIT, REVIEW), action(REVIEW, PUBLISH, PUBLISHED, Optional.of(ARCHIVE)),
                        move(PUBLISHED, ARCHIVE, ARCHIVED)),
                OutlineParts.policies(DocOutlines.STATES),
                List.of(new WatchOutline(ARCHIVED, List.of(SUBMIT)))));
        outlines.add(DocOutlines.of(Set.of(),
                move(DRAFT, SUBMIT, REVIEW), move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(new MachineOutline(DocOutlines.MACHINE, DocOutlines.STATES, DocOutlines.CATALOG, DRAFT,
                Set.of(ARCHIVED), Set.of(REVIEW),
                List.of(move(DRAFT, SUBMIT, REVIEW), move(DRAFT, SUBMIT, PUBLISHED),
                        action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()), move(REVIEW, SEND_BACK, DRAFT),
                        move(PUBLISHED, ARCHIVE, ARCHIVED)),
                List.of(new PolicyOutline(DRAFT, " ", Map.of(PUBLISH, "not from a draft")),
                        new PolicyOutline(DRAFT, "twice", Map.of()),
                        new PolicyOutline(REVIEW, "in review", Map.of(PUBLISH, "already declared")),
                        new PolicyOutline(PUBLISHED, "published", Map.of()),
                        new PolicyOutline(ARCHIVED, "archived", Map.of())),
                List.of()));
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                new TransitionOutline(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, Optional.of(DISCARD)),
                new TransitionOutline(DRAFT, DISCARD, ARCHIVED, TransitionKind.MOVE, Optional.empty()),
                action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()), move(REVIEW, SEND_BACK, DRAFT),
                move(PUBLISHED, ARCHIVE, ARCHIVED)));
        return outlines;
    }

    /** The fixtures of the validator test that declare {@code recover} transitions. */
    private static List<MachineOutline> recoveryFixturesOfTheValidatorTest() {
        List<MachineOutline> outlines = new ArrayList<>();
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.of(SEND_BACK), SEND_BACK),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), PUBLISH),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(DRAFT, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), SEND_BACK),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), SEND_BACK),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                recovering(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, Optional.empty(), DISCARD),
                action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()), move(REVIEW, SEND_BACK, DRAFT),
                move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), ARCHIVE, ARCHIVE),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.of(ARCHIVE), ARCHIVE),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        outlines.add(DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.of(RETOUCH), DISCARD, ARCHIVE),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED)));
        return outlines;
    }

    private static MachineOutline outline(MachineName name, Set<StateName> terminals, Set<StateName> cycleAllowed,
            List<TransitionOutline> transitions, List<PolicyOutline> policies, List<WatchOutline> watches) {
        return new MachineOutline(name, STATES, CATALOG, A, terminals, cycleAllowed, transitions, policies,
                watches);
    }
}
