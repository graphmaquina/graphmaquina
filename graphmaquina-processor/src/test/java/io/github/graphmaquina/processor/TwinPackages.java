package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.Map;

/**
 * Two packages that hold a machine each, over types whose simple names are the same in both, and the set of a third
 * package that holds the two machines.
 */
final class TwinPackages {

    static final PackageName A = new PackageName("a");
    static final PackageName B = new PackageName("b");

    /** The companions of the two machines. */
    static final TypeName A_RUNTIME = new TypeName("a.ThingsRuntime");
    static final TypeName B_RUNTIME = new TypeName("b.ThingsRuntime");

    /** The set {@code fx.Both}, which imports neither machine. */
    static final String BOTH = """
            package fx;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            @StateGraphs
            public interface Both extends Machines {
                a.Things first();
                b.Things second();
            }
            """;

    private TwinPackages() { }

    /** Adds the package {@code name} to {@code sources}: Status, Step, Thing and a minimal Things machine over them. */
    static void put(Map<TypeName, String> sources, PackageName name) {
        put(sources, name, "");
    }

    /** The same, with {@code elementsText}, which start with a comma, at the end of the machine's Definition. */
    static void put(Map<TypeName, String> sources, PackageName name, String elementsText) {
        sources.put(name.type(new SimpleName("Status")),
                Fixtures.declaring(name) + "public enum Status { OPEN, DONE }\n");
        sources.put(name.type(new SimpleName("Step")), Fixtures.declaring(name) + "public enum Step { FINISH }\n");
        sources.put(name.type(new SimpleName("Thing")), """
                package %s;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Thing {
                    @GraphProperty private Status status = Status.OPEN;
                    @GraphProperty public String getId() { return "thing"; }
                    public Status getStatus() { return status; }
                    public void setStatus(Status status) { this.status = status; }
                }
                """.formatted(name));
        sources.put(name.type(new SimpleName("Things")), """
                package %1$s;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static %1$s.Status.DONE;
                import static %1$s.Status.OPEN;
                import static %1$s.Step.FINISH;
                @GenerateGraphApi(reasons = fx.Refusal.class)
                @ThingsGraph.Definition(initial = OPEN, terminals = DONE, state = ThingRefs.Status.class, \
                id = ThingRefs.Id.class%2$s)
                @ThingsGraph.StatePolicy(state = OPEN, otherwise = fx.Refusal.THING_FINISHED)
                public interface Things extends Machine<Thing, Status, Step> {
                    @ThingsGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                    Outcome<Thing, Status, Step> finish(Thing thing);
                }
                """.formatted(name, elementsText));
    }
}
