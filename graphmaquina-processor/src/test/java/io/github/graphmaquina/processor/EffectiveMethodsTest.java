package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.processor.model.Binding;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.type.DeclaredType;
import org.junit.jupiter.api.Test;

/** The methods a host has with the role each one plays, asked for directly, round by round. */
class EffectiveMethodsTest {

    /**
     * A host whose supertype another processor generates has in the second round what that supertype gives it: the
     * hook it inherits, and the role of the contract its own unmarked override keeps. Neither is there to be read in
     * the first round, so what was answered then must be forgotten.
     */
    @Test
    void aSupertypeALaterRoundBringsGivesTheHostItsMethodsAndRoles() {
        List<Map<String, String>> listed = new ArrayList<>();
        EffectiveMethods[] kept = new EffectiveMethods[1];

        Compilation.Result result = Probe.process(Map.of(FxTypes.HOST, """
                package fx;
                public final class Host extends Contract {
                    @Override public void archived(String entity) { }
                }
                """), List.of((ProcessingEnvironment environment) -> {
                    kept[0] = new EffectiveMethods(new Signatures(environment.getElementUtils(),
                            environment.getTypeUtils()));
                    listed.add(roles(kept[0], environment));
                    generate(environment, new TypeName("fx.Contract"), """
                            package fx;
                            import io.github.graphmaquina.annotation.GraphHook;
                            public class Contract {
                                @GraphHook public void archived(String entity) { }
                                @GraphHook public void notified(String entity) { }
                            }
                            """);
                }, (ProcessingEnvironment environment) -> {
                    kept[0].forget();
                    listed.add(roles(kept[0], environment));
                }));

        assertEquals(List.of(Map.of(), Map.of("archived", "HOOK", "notified", "HOOK")), listed, result.describe());
    }

    /** Only an action or a guard may answer later: a result of any other role is never awaited, whatever its type. */
    @Test
    void onlyAnActionOrAGuardThatReturnsAStageIsAsynchronous() {
        Map<String, Boolean> async = new TreeMap<>();

        Compilation.Result result = Probe.process(Map.of(FxTypes.HOST, """
                package fx;
                import io.github.graphmaquina.annotation.*;
                import java.util.concurrent.CompletableFuture;
                import java.util.concurrent.CompletionStage;
                public abstract class Host {
                    @GraphAction public abstract CompletionStage<String> actionLater();
                    @GraphAction public abstract String actionNow();
                    @GraphGuard public abstract CompletableFuture<String> guardLater();
                    @GraphGuard public abstract String guardNow();
                    @GraphHook public abstract void hook();
                    @GraphCondition public abstract boolean condition();
                    @GraphLookup public abstract CompletionStage<String> lookup();
                }
                """), List.of((ProcessingEnvironment environment) -> {
                    EffectiveMethods effective = new EffectiveMethods(new Signatures(environment.getElementUtils(),
                            environment.getTypeUtils()));
                    for (Binding binding : effective.of(host(environment))) {
                        async.put(binding.method().getSimpleName().toString(), binding.async());
                    }
                }));

        assertEquals(Map.of("actionLater", true, "actionNow", false, "guardLater", true, "guardNow", false,
                "hook", false, "condition", false, "lookup", false), async, result.describe());
    }

    /** The role of each method of {@code fx.Host} that carries one, by name. */
    private static Map<String, String> roles(EffectiveMethods effective, ProcessingEnvironment environment) {
        Map<String, String> roles = new TreeMap<>();
        for (Binding binding : effective.of(host(environment))) {
            roles.put(binding.method().getSimpleName().toString(), binding.role().name());
        }
        return roles;
    }

    private static DeclaredType host(ProcessingEnvironment environment) {
        return (DeclaredType) environment.getElementUtils().getTypeElement(FxTypes.HOST.value()).asType();
    }

    private static void generate(ProcessingEnvironment environment, TypeName type, String source) {
        try (Writer writer = environment.getFiler().createSourceFile(type.value()).openWriter()) {
            writer.write(source);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
