package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * What the processor does more of as a compilation grows. Each test compiles two projects that differ only in size,
 * behind {@link CountingProcessor}, and requires the count of an operation whose cost grows with the whole compilation
 * to stay the same: the scans of a round, which visit every element of it, do not multiply with the machines, and the
 * listings of a host's members, which visit every member, do not multiply with the references to it. A round is
 * scanned once for each annotation it is scanned for, however many readers ask for the elements that carry it, the
 * values of an edge are read once, however many of them its reader looks up, the members of an entity are listed as
 * many times however many accessor names the conventions probe on it, and the supertypes of a host are walked as many
 * times however many members it exports.
 */
class ProcessorScaleTest {

    private static final PackageName SCALE = new PackageName("scale");

    /** The annotation of the edges of the first machine. */
    private static final TypeName EDGE = new TypeName("scale.M0Graph.Transition");

    private static final int STATES = 10;

    /** The types a machine has to itself: its facade, its two enums, its entity and the host of its actions. */
    @RequiredArgsConstructor
    private enum Part {
        FACADE('M', ""),
        STATUS('M', "Status"),
        TRANSITION('M', "Transition"),
        ENTITY('E', ""),
        HOST('H', "");

        private final char letter;
        private final String suffix;

        /** The name of this type of the {@code i}-th machine. */
        TypeName of(int i) {
            return SCALE.type(new SimpleName(letter + Integer.toString(i) + suffix));
        }
    }

    /**
     * The first round is scanned for the generated vocabulary once, for every vocabulary annotation type at a time,
     * however many machines, and so annotation types, the compilation declares.
     */
    @Test
    void scansEachRoundAsManyTimesWhateverTheNumberOfMachines() {
        List<Integer> few = scans(project(4, STATES - 1));
        List<Integer> many = scans(project(16, STATES - 1));

        assertEquals(few, many, "scans per round with 4 machines, then with 16");
    }

    /**
     * A round is scanned once for each annotation, or set of annotations, it is scanned for: the facades and the sets
     * of a round, which more than one reader asks for, are listed once and handed to each of them.
     */
    @Test
    void scansEachRoundOnceForEachAnnotation() {
        scans(project(4, STATES - 1));

        assertFalse(CountingProcessor.SCANNED_PER_ROUND.isEmpty(), "no round was counted");
        for (List<Set<TypeName>> round : CountingProcessor.SCANNED_PER_ROUND) {
            assertEquals(new ArrayList<>(new LinkedHashSet<>(round)), round, "what one round was scanned for");
        }
    }

    /**
     * A host is listed once per round, however many edges run an action of it: neither resolving each reference, nor
     * checking what its companion may name, nor writing each call lists the host's members again.
     */
    @Test
    void listsTheMembersOfAHostAsManyTimesWhateverTheNumberOfReferences() {
        int few = listings(project(1, 20));
        int many = listings(project(1, 80));

        assertEquals(few, many, "listings of the members of scale.H0 with 20 edges that run its actions, then 80");
    }

    /**
     * The values of each edge are read from javac once, defaults included, though reading an edge looks up each of its
     * elements, some of them twice: every edge of the project is declared on its facade, so only the reader of the
     * edges asks for them.
     */
    @Test
    void readsTheValuesOfEachEdgeOnce() {
        scans(project(1, 20));

        Map<CountingProcessor.ReadAnnotation, Integer> edges = new LinkedHashMap<>();
        CountingProcessor.VALUE_READINGS.forEach((CountingProcessor.ReadAnnotation annotation, Integer readings) -> {
            if (annotation.type().equals(EDGE)) {
                edges.put(annotation, readings);
            }
        });
        assertEquals(20, edges.size(), "the edges whose values were read: " + edges.keySet());
        edges.forEach((CountingProcessor.ReadAnnotation annotation, Integer readings) ->
                assertEquals(1, readings, "the readings of " + annotation));
    }

    /**
     * The conventions probe three reader names on the entity, then a writer name for each alternative they try: the
     * {@code setP} one alone when the entity has it, both when only {@code p(x)} writes the state. Either way the
     * entity's members are listed as many times, since each name is looked up among the members the round listed.
     */
    @Test
    void listsTheMembersOfAnEntityAsManyTimesWhateverTheNamesTheConventionsProbe() {
        Map<TypeName, String> fluent = project(1, STATES - 1);
        Map<TypeName, String> setter = project(1, STATES - 1);
        TypeName entity = Part.ENTITY.of(0);
        setter.put(entity, setter.get(entity).replace("public void status(", "public void setStatus("));

        int probingOneWriterName = listings(setter, entity);
        int probingTwoWriterNames = listings(fluent, entity);

        assertEquals(probingOneWriterName, probingTwoWriterNames,
                "listings of the members of scale.E0 written by setStatus(x), then by status(x)");
    }

    /**
     * The supertypes of a host are walked once per round, however many of its members are checked against the
     * contracts they override: each walk asks javac for the host's own direct supertypes first.
     */
    @Test
    void walksTheSupertypesOfAHostAsManyTimesWhateverTheNumberOfItsMembers() {
        int few = supertypeQueries(project(1, 20));
        int many = supertypeQueries(project(1, 80));

        assertEquals(few, many, "queries of the direct supertypes of scale.H0 with 20 exported actions, then 80");
    }

    private static int supertypeQueries(Map<TypeName, String> sources) {
        scans(sources);
        return CountingProcessor.SUPERTYPE_QUERIES.getOrDefault(new RenderedType(Part.HOST.of(0).value()), 0);
    }

    private static int listings(Map<TypeName, String> sources) {
        return listings(sources, Part.HOST.of(0));
    }

    private static int listings(Map<TypeName, String> sources, TypeName type) {
        CountingProcessor.reset();
        Compilation.Result result = Compilation.compileWithoutLifecycle(Compilation.prepare(sources),
                Compilation.processors(CountingProcessor.class));
        assertTrue(result.success(), result.describe());
        return CountingProcessor.MEMBER_LISTINGS.getOrDefault(type, 0);
    }

    private static List<Integer> scans(Map<TypeName, String> sources) {
        CountingProcessor.reset();
        Compilation.Result result = Compilation.compileWithoutLifecycle(Compilation.prepare(sources),
                Compilation.processors(CountingProcessor.class));
        assertTrue(result.success(), result.describe());
        return new ArrayList<>(CountingProcessor.SCANS_PER_ROUND);
    }

    /**
     * {@code machines} machines of package {@code scale}, each with ten states in a line, a policy for each state but
     * the terminal one, and {@code transitions} edges, at least nine, the {@code t}-th leaving state {@code t % 9}
     * for the next one, each running its own action of the machine's own host.
     */
    static Map<TypeName, String> project(int machines, int transitions) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        for (int machine = 0; machine < machines; machine++) {
            machine(sources, machine, transitions);
        }
        return sources;
    }

    private static void machine(Map<TypeName, String> sources, int i, int transitions) {
        TypeName states = Part.STATUS.of(i);
        TypeName ids = Part.TRANSITION.of(i);
        sources.put(states, EnumSources.numbered(states, 'S', STATES));
        sources.put(ids, EnumSources.numbered(ids, 'T', transitions));
        sources.put(Part.ENTITY.of(i), entity(i));
        sources.put(Part.HOST.of(i), host(i, transitions));
        sources.put(Part.FACADE.of(i), facade(i, transitions));
    }

    private static String entity(int i) {
        return """
                package scale;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class E%1$d {
                    @GraphProperty private M%1$dStatus status = M%1$dStatus.S0;
                    @GraphProperty public String id() { return "e"; }
                    public M%1$dStatus status() { return status; }
                    public void status(M%1$dStatus value) { status = value; }
                }
                """.formatted(i);
    }

    private static String host(int i, int transitions) {
        StringBuilder host = new StringBuilder("""
                package scale;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public final class H%1$d {
                """.formatted(i));
        for (int a = 0; a < transitions; a++) {
            host.append("    @GraphAction public ActionOutcome a").append(a).append("(TransitionContext<E").append(i)
                    .append(", M").append(i).append("Status, M").append(i)
                    .append("Transition> context) { return ActionOutcome.ok(); }\n");
        }
        return host.append("}\n").toString();
    }

    private static String facade(int i, int transitions) {
        StringBuilder facade = new StringBuilder("""
                package scale;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import static scale.M%1$dStatus.*;
                import static scale.M%1$dTransition.*;
                @GenerateGraphApi
                @M%1$dGraph.Definition(initial = S0, terminals = S%2$d, state = E%1$dRefs.Status.class,
                    id = E%1$dRefs.Id.class)
                """.formatted(i, STATES - 1));
        for (int s = 0; s < STATES - 1; s++) {
            facade.append("@M").append(i).append("Graph.StatePolicy(state = S").append(s)
                    .append(", otherwise = \"no\")\n");
        }
        for (int t = 0; t < transitions; t++) {
            int from = t % (STATES - 1);
            facade.append("@M").append(i).append("Graph.Transition(id = T").append(t).append(", from = S")
                    .append(from).append(", to = S").append(from + 1).append(", action = H").append(i)
                    .append("Refs.A").append(t).append(".class)\n");
        }
        facade.append("public interface M").append(i).append(" extends Machine<E").append(i).append(", M")
                .append(i).append("Status, M").append(i).append("Transition> {\n}\n");
        return facade.toString();
    }
}
