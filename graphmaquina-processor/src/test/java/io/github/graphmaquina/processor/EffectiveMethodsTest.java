package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.name.MemberName;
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
        List<Map<MemberName, SymbolKind>> listed = new ArrayList<>();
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

        assertEquals(List.of(Map.of(), Map.of(new MemberName("archived"), SymbolKind.HOOK,
                new MemberName("notified"), SymbolKind.HOOK)), listed, result.describe());
    }

    /** Only an action or a guard may answer later: a result of any other role is never awaited, whatever its type. */
    @Test
    void onlyAnActionOrAGuardThatReturnsAStageIsAsynchronous() {
        Map<MemberName, Boolean> async = new TreeMap<>();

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
                        async.put(name(binding), binding.async());
                    }
                }));

        assertEquals(Map.of(new MemberName("actionLater"), true, new MemberName("actionNow"), false,
                new MemberName("guardLater"), true, new MemberName("guardNow"), false, new MemberName("hook"), false,
                new MemberName("condition"), false, new MemberName("lookup"), false), async, result.describe());
    }

    /** The role of each method of {@code fx.Host} that carries one, by name. */
    private static Map<MemberName, SymbolKind> roles(EffectiveMethods effective,
            ProcessingEnvironment environment) {
        Map<MemberName, SymbolKind> roles = new TreeMap<>();
        for (Binding binding : effective.of(host(environment))) {
            roles.put(name(binding), binding.role());
        }
        return roles;
    }

    /** The name of the method {@code binding} binds. */
    private static MemberName name(Binding binding) {
        return new MemberName(binding.method().getSimpleName().toString());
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
