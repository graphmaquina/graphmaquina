package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * An export that does not hold is reported once, where the declaration at fault is, and nothing is generated on it.
 * Most of these exports held when the generator read them: a source edited between the two stages is what a build that
 * runs javac on stale generated sources compiles.
 */
class UnheldExportTest {

    private static final TypeName LABELLED_NAME = new TypeName("fx.Labelled");
    private static final TypeName ENTITY = new TypeName("fx.Entity");

    /** An entity type with one marked getter, whose marker, access and kind the edits change. */
    private static final String LABELLED = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public final class Labelled {
                @GraphProperty
                public String label() { return "x"; }
            }
            """;

    /**
     * A base host and the host that inherits its action both export the one declaration, which is no action. It is
     * reported once, and neither export holds: a machine that runs the action through either host gets no companion and
     * no second error.
     */
    @ParameterizedTest
    @ValueSource(strings = {"BaseActionsRefs", "SubActionsRefs"})
    void aDeclarationTwoExportsReachIsReportedOnceAndHoldsForNeither(String references) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.BASE_ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.TransitionContext;
                public class BaseActions {
                    @GraphAction
                    public String publish(TransitionContext<Doc, DocStatus, DocTransition> context) { return ""; }
                }
                """);
        sources.put(new TypeName("fx.SubActions"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings
                public final class SubActions extends BaseActions { }
                """);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("DocActionsRefs", references));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("ERROR BaseActions.java:5:5 [" + DiagnosticCode.SG604 + "] fx.BaseActions.publish does not"
                + " have the signature of an action: expected ActionOutcome or CompletionStage<ActionOutcome> from one"
                + " TransitionContext"), result.located());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    /**
     * A class whose static hook a host exports becomes an interface the host implements: the host no longer inherits
     * the hook, which the generated code calls through it.
     */
    @Test
    void aStaticMethodOfAClassThatBecameAnInterfaceIsNoLongerInherited() {
        String hooks = """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public class Hooks {
                    @GraphHook public static void announced(Doc doc) { }
                }
                """;
        String host = """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings
                public class Host extends Hooks { }
                """;

        Compilation.Result result = edited(Map.of(FxTypes.HOOKS, hooks, FxTypes.HOST, host),
                Map.of(FxTypes.HOOKS, hooks.replace("class Hooks", "interface Hooks"),
                        FxTypes.HOST, host.replace("extends", "implements")));

        assertEquals(List.of("ERROR Hooks.java:4:5 [" + DiagnosticCode.SG604 + "] fx.HostRefs.Announced exports"
                + " fx.Hooks.announced through fx.Host, which does not inherit it: neither a class nor an interface"
                + " inherits a static method of an interface"), result.located());
    }

    /** A property is still what it was read as: a field of a getter's name is not that getter, nor the reverse. */
    @Test
    void aPropertyIsNoLongerDeclaredOnceItsGetterBecomesAFieldOrItsFieldAGetter() {
        String field = LABELLED.replace("label() { return \"x\"; }", "label = \"x\";");
        String exports = "ERROR Labelled.java:3:14 [" + DiagnosticCode.SG604 + "] fx.LabelledRefs.Label exports the"
                + " property label of fx.Labelled, which no longer declares ";

        Compilation.Result getterGone = edited(Map.of(LABELLED_NAME, LABELLED), Map.of(LABELLED_NAME, field));
        Compilation.Result fieldGone = edited(Map.of(LABELLED_NAME, field), Map.of(LABELLED_NAME, LABELLED));

        assertAll(() -> assertEquals(List.of(exports + "a getter label"), getterGone.located()),
                () -> assertEquals(List.of(exports + "a field label"), fieldGone.located()));
    }

    /**
     * An exported getter that generated code cannot call on an entity is reported at the marker that exports it, and at
     * the getter itself once the marker is gone too.
     */
    @Test
    void aGetterThatIsNoLongerPublicIsReportedAtItsMarkerOrElseAtItself() {
        String closed = LABELLED.replace("public String", "protected String");
        String unmarked = closed.replace("    @GraphProperty\n", "")
                .replace("import io.github.graphmaquina.annotation.GraphProperty;\n", "");
        String message = " [" + DiagnosticCode.SG604 + "] fx.Labelled.label exports the property label, so it must be a"
                + " public instance method: generated code calls it on the entity";

        Compilation.Result atMarker = edited(Map.of(LABELLED_NAME, LABELLED), Map.of(LABELLED_NAME, closed));
        Compilation.Result atGetter = edited(Map.of(LABELLED_NAME, LABELLED), Map.of(LABELLED_NAME, unmarked));

        assertAll(() -> assertEquals(List.of("ERROR Labelled.java:4:5" + message), atMarker.located()),
                () -> assertEquals(List.of("ERROR Labelled.java:3:22" + message), atGetter.located()));
    }

    /**
     * The validator is given a manifest whose hosts and declaring types are gone from the compilation, two of them the
     * former supertypes of types that remain. It names every export of theirs, and says of each what is missing. In a
     * build the manifest's own verification stops such a manifest first, so the validator is asked directly here.
     */
    @Test
    void anExportWhoseHostOrDeclaringTypeIsGoneDoesNotHold() throws IOException {
        Map<TypeName, String> generated = new LinkedHashMap<>();
        generated.put(FxTypes.HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public class Hooks {
                    @GraphHook public void announced(String entity) { }
                }
                """);
        generated.put(FxTypes.NAMED, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public class Named {
                    @GraphProperty public String id() { return "x"; }
                }
                """);
        generated.put(FxTypes.HOST, bindings("Host extends Hooks"));
        generated.put(ENTITY, bindings("Entity extends Named"));
        CompileManifest manifest = ManifestCodec.readCompile(
                Compilation.prepare(generated).generation().annotationManifest());
        Set<TypeName> invalid = new LinkedHashSet<>();

        Compilation.Result result = Probe.process(Map.of(FxTypes.HOST, bindings("Host"), ENTITY, bindings("Entity")),
                List.of((ProcessingEnvironment environment) -> {
                    Signatures signatures = new Signatures(environment.getElementUtils(), environment.getTypeUtils());
                    invalid.addAll(new ExportValidator(signatures, new EffectiveMethods(signatures),
                            new Diagnostics(environment)).validate(manifest));
                }));

        String code = " [" + DiagnosticCode.SG604 + "] ";
        assertEquals(Set.of(new TypeName("fx.HooksRefs.Announced"), new TypeName("fx.NamedRefs.Id"),
                new TypeName("fx.HostRefs.Announced"), new TypeName("fx.EntityRefs.Id")), invalid, result.describe());
        assertEquals(Set.of("ERROR -:-1:-1" + code
                        + "fx.HooksRefs.Announced exports members of fx.Hooks, which this compilation does not declare",
                "ERROR -:-1:-1" + code
                        + "fx.NamedRefs.Id exports members of fx.Named, which this compilation does not declare",
                "ERROR -:-1:-1" + code + "fx.HostRefs.Announced exports fx.Hooks.announced, whose declaring type this"
                        + " compilation does not declare",
                "ERROR Entity.java:4:8" + code + "fx.EntityRefs.Id exports the property id of fx.Named, which this"
                        + " compilation does not declare"), Set.copyOf(result.located()));
    }

    /** A type of the package {@code fx} that exports everything it inherits. */
    private static String bindings(String declaration) {
        return """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings
                public class %s { }
                """.formatted(declaration);
    }

    /**
     * Generates for the minimal machine and {@code hosts}, and compiles with {@code edits} in place of the hosts of
     * their names.
     */
    private static Compilation.Result edited(Map<TypeName, String> hosts, Map<TypeName, String> edits) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.putAll(hosts);
        Compilation.Prepared prepared = Compilation.prepare(sources);
        for (Map.Entry<TypeName, String> edit : edits.entrySet()) {
            Path original = Compilation.sourceFile(prepared.request().sources().get(0), edit.getKey());
            try {
                Files.writeString(original, edit.getValue(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        return Compilation.compilePrepared(prepared);
    }
}
