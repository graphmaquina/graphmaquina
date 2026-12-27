package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.SharedParts.Parameters;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The choices a facade declares with its generated {@code Choice}: what the processor refuses in them, all as
 * {@code SG516}, each rule with a message of its own. A choice is declared on an abstract method of its own, as
 * {@code Outcome<E, S, T> name(E)} or {@code name(E, I)} to run it, or as {@code ChoiceEligibility<E, S, T>} to
 * check it. Its candidates are at least one identifier, each named once, declared by an edge, no exit of a
 * sub-machine, and run by no operation whose input differs from the choice's.
 *
 * <p>Every case is an error. Each fixture is otherwise valid, so the error a test expects is the only one the
 * compilation reports; {@link TypedChoiceGenerationTest} compiles the choices that are valid. The results are named
 * in full, so no fixture has to import them.</p>
 */
class TypedChoiceDiagnosticsTest {

    /** The operation of {@link TypedFixtures#minimal()}, as its facade spells it. */
    private static final String PUBLISH = "    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);\n";

    /** What {@code SG516} says of an input a candidate's operation does not take. */
    private static final String SAME_INPUT =
            ": a Choice takes the same input as each operation that executes one of its candidates";

    /** The choice most fixtures declare. */
    private static final MemberName PICK = new MemberName("pick");

    /** The declarations of {@link #PICK} that leave the shape of a choice. */
    @RequiredArgsConstructor
    private enum Misshapen {
        WITHOUT_ENTITY("", Parameters.NONE),
        OF_ANOTHER_ENTITY("", Parameters.ANOTHER_ENTITY),
        WITH_TWO_INPUTS("", Parameters.TWO_INPUTS),
        WITH_VARARGS("", Parameters.VARARGS),
        WITH_A_TYPE_PARAMETER("<X> ", Parameters.ENTITY);

        private final String typeParameters;
        private final Parameters parameters;

        /** The declaration as a facade spells it, its result included. */
        String declaration() {
            return typeParameters + SharedParts.OUTCOME + " " + PICK + "(" + parameters + ")";
        }

        /** The declaration without its result, which names the case. */
        @Override
        public String toString() {
            return typeParameters + PICK + "(" + parameters + ")";
        }
    }

    @Test
    void aChoiceThatReturnsNeitherAnOutcomeNorAChoiceEligibilityIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                "    @DocsGraph.Choice(PUBLISH)\n"
                + "    io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition> pick(Doc doc);\n"));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick must return Outcome<Doc, DocStatus, DocTransition>,"
                + " to run the choice, or ChoiceEligibility<Doc, DocStatus, DocTransition>, to check it"),
                result.errors(), result.describe());
    }

    /** No entity, another entity, two inputs, varargs and a method type parameter all leave the shape. */
    @ParameterizedTest
    @EnumSource
    void aChoiceThatTakesAnythingButTheEntityAndOneInputIsRefused(Misshapen choice) {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                "    @DocsGraph.Choice(PUBLISH)\n    " + choice.declaration() + ";\n"));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick must be declared as pick(Doc) or pick(Doc, I), the"
                + " entity and at most one input, without varargs or method type parameters"), result.errors(),
                choice + "\n" + result.describe());
    }

    /** The method is still read as the operation its Transition declares, so its signature is no further error. */
    @Test
    void aChoiceOnAnOperationIsRefused() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS)
                .replace(PUBLISH, "    @DocsGraph.Choice(PUBLISH)\n" + PUBLISH));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] publish carries a Choice and a Transition: a Choice is"
                + " declared on a method of its own, without a Transition or a Check"), result.errors(),
                result.describe());
    }

    /** The method is read as neither a check nor a choice, so its result is no further error. */
    @Test
    void aChoiceOnACheckIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                "    @DocsGraph.Choice(PUBLISH)\n"
                + "    @DocsGraph.Check(id = PUBLISH)\n"
                + "    io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition> canPublish(Doc doc);\n"));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] canPublish carries a Choice and a Check: a Choice is"
                + " declared on a method of its own, without a Transition or a Check"), result.errors(),
                result.describe());
    }

    @Test
    void aChoiceOfNoCandidateIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                choice(PICK, Parameters.ENTITY)));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick names no candidate: a Choice names at least one"
                + " identifier"), result.errors(), result.describe());
    }

    @Test
    void aChoiceThatNamesACandidateTwiceIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                choice(PICK, Parameters.ENTITY, TypedFixtures.PUBLISH, TypedFixtures.PUBLISH)));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick names PUBLISH twice: a Choice names each candidate"
                + " once"), result.errors(), result.describe());
    }

    @Test
    void aChoiceOfAnIdentifierNoEdgeDeclaresIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                choice(PICK, Parameters.ENTITY, TypedFixtures.PUBLISH, new TransitionName("ARCHIVE"))));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick names ARCHIVE, which no edge of Docs declares: each"
                + " candidate of a Choice is the identifier of an edge"), result.errors(), result.describe());
    }

    @Test
    void aChoiceOfAnExitIsRefused() {
        Map<TypeName, String> sources = TypedSubmachineTest.bound(TypedSubmachineTest.BOUND);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(PUBLISH, PUBLISH
                + choice(PICK, Parameters.ENTITY, TypedFixtures.PUBLISH, new TransitionName("COMPLETE"))));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick names COMPLETE, an exit of the sub-machine of"
                + " Docs.REVIEW, which only the sub-machine runs: a Choice cannot name an exit"), result.errors(),
                result.describe());
    }

    @Test
    void aChoiceWithoutTheInputOfACandidatesOperationIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.INPUT,
                choice(PICK, Parameters.ENTITY, TypedFixtures.PUBLISH)));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick names PUBLISH, which publish executes with an input"
                + " of type java.lang.String, while pick takes no input" + SAME_INPUT), result.errors(),
                result.describe());
    }

    @Test
    void aChoiceWithAnInputACandidatesOperationDoesNotTakeIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                choice(PICK, Parameters.INPUT, TypedFixtures.PUBLISH)));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick names PUBLISH, which publish executes with no input,"
                + " while pick takes an input of type java.lang.String" + SAME_INPUT), result.errors(),
                result.describe());
    }

    @Test
    void aChoiceWithAnotherInputTypeThanACandidatesOperationIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.INPUT,
                choice(PICK, Parameters.WIDER_INPUT, TypedFixtures.PUBLISH)));

        assertEquals(List.of("[" + DiagnosticCode.SG516 + "] pick names PUBLISH, which publish executes with an input"
                + " of type java.lang.String, while pick takes an input of type java.lang.CharSequence" + SAME_INPUT),
                result.errors(), result.describe());
    }

    /**
     * The operation is refused for its signature, and only that refusal is reported: its Transition still names
     * PUBLISH, though no edge declares it, so the choice adds no SG516.
     */
    @Test
    void aChoiceOfAnOperationRefusedForItsSignatureReportsThatRefusalAlone() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.TWO_INPUTS,
                choice(PICK, Parameters.ENTITY, TypedFixtures.PUBLISH)));

        assertEquals(List.of("[" + DiagnosticCode.SG504
                + "] an operation is declared as Outcome<Doc, DocStatus, DocTransition> publish(Doc)"
                + " or publish(Doc, I), without varargs or method type parameters on input operations"),
                result.errors(), result.describe());
    }

    /** The edge the interface declares is refused for its own error, and only that error is reported. */
    @Test
    void aChoiceOfAnEdgeRefusedOnTheInterfaceReportsThatRefusalAlone() {
        Map<TypeName, String> sources = TypedChoiceGenerationTest.choosing(
                TypedChoiceGenerationTest.review(TypedChoiceGenerationTest.REJECT, TypedChoiceGenerationTest.APPROVE));
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("@DocsGraph.Transition(id = APPROVE, from = DRAFT,"
                + " to = PUBLISHED)", "@DocsGraph.Transition(id = APPROVE, from = DRAFT, to = PUBLISHED,"
                + " action = DocActionsRefs.Publish.class, failsOn = Exception.class)"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.errors().size(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG302), result.describe());
    }

    @Test
    void aChoiceOnADefaultMethodIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY, """
                    @DocsGraph.Choice(PUBLISH)
                    default Outcome<Doc, DocStatus, DocTransition> pick(Doc doc) {
                        throw new UnsupportedOperationException();
                    }
                """));

        assertEquals(List.of("[" + DiagnosticCode.SG504
                + "] pick is a default method, so its fx.DocsGraph.Choice is never read: a"
                + " Choice is declared on an abstract method of Docs"), result.errors(), result.describe());
    }

    /** A method of {@code Machine} is implemented by the companion already, so it can be no choice. */
    @Test
    void aChoiceOnARedeclarationOfAMachineMethodIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                choice(new MemberName("reevaluate"), Parameters.ENTITY, TypedFixtures.PUBLISH)));

        assertEquals(List.of("[" + DiagnosticCode.SG504
                + "] reevaluate overrides Machine.reevaluate, which the generated companion"
                + " implements already: give the method another name"), result.errors(), result.describe());
    }

    /** The Choice of another machine is that machine's vocabulary, so the method carries none of its own facade. */
    @Test
    void aChoiceOfAnotherMachineIsMisplacedVocabulary() {
        Map<TypeName, String> sources = TypedSubmachineTest.bound(TypedSubmachineTest.BOUND);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(PUBLISH, PUBLISH
                + "    @PagesGraph.Choice(PageTransition.FINISH)\n    " + SharedParts.OUTCOME
                + " finish(Doc doc);\n"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG606
                + "] fx.PagesGraph.Choice is the vocabulary of fx.Pages, not of fx.Docs",
                "[" + DiagnosticCode.SG504
                        + "] finish must carry at least one Transition, Check or Choice of its own graph vocabulary"),
                result.errors(), result.describe());
    }

    /**
     * The minimal fixture with {@code parameters} as those of its operation and {@code members} declared after it.
     * Its identifiers gain {@code FAIL} and {@code ARCHIVE}, which no edge declares.
     */
    private static Map<TypeName, String> minimal(Parameters parameters, String members) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOC_TRANSITION, "package fx;\npublic enum DocTransition { PUBLISH, FAIL, ARCHIVE }\n");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(PUBLISH,
                "    Outcome<Doc, DocStatus, DocTransition> publish(" + parameters + ");\n" + members));
        return sources;
    }

    /** The choice {@code name} of {@code candidates}, which takes {@code parameters}, under the result that runs it. */
    private static String choice(MemberName name, Parameters parameters, TransitionName... candidates) {
        return "    @DocsGraph.Choice(" + TypedChoiceGenerationTest.listed(candidates) + ")\n    "
                + SharedParts.OUTCOME + " " + name + "(" + parameters + ");\n";
    }
}
