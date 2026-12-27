package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.Bootstrap;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacCode;
import io.github.graphmaquina.name.GuardName;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the constants that hold the runtime names of the callbacks a generated symbol type exports: {@code NAME},
 * of the type of the role's name, for a guard, a hook or a condition, one constant per role when the family exports
 * several, and none for an action, which is named after the operation that runs it, nor for a property or a lookup.
 */
class CallbackNameConstantTest {

    /** The constant of a symbol of one role. */
    private static final MemberName NAME = new MemberName("NAME");
    /** The constant of the guard, in a symbol of several roles. */
    private static final MemberName GUARD_NAME = new MemberName("GUARD_NAME");
    private static final MemberName ACTION_NAME = new MemberName("ACTION_NAME");
    /** The guard of {@link #APPROVED}, and the symbol type exported for it. */
    private static final MemberName APPROVED_MEMBER = new MemberName("approved");
    private static final SimpleName APPROVED_SYMBOL = new SimpleName("Approved");
    private static final CompilationId COMPILATION = new CompilationId("callback-names");

    private static final String APPROVED = """
        @GraphGuard public boolean approved(Doc doc) { return true; }
        """;

    @TempDir
    Path directory;

    @Test
    void aGuardAHookAndAConditionCarryTheirRuntimeName() {
        String refs = refsOf("""
            @GraphGuard public boolean approved(Doc doc) { return true; }
            @GraphHook public void announce(Doc doc) { }
            @GraphCondition public boolean settled(Doc doc, int level) { return true; }
            """);

        assertTrue(bodyOf(refs, APPROVED_SYMBOL)
                .contains(constant(NameType.GUARD, NAME, APPROVED_MEMBER)), refs);
        assertTrue(bodyOf(refs, new SimpleName("Announce"))
                .contains(constant(NameType.HOOK, NAME, new MemberName("announce"))), refs);
        assertTrue(bodyOf(refs, new SimpleName("Settled"))
                .contains(constant(NameType.CONDITION, NAME, new MemberName("settled"))), refs);
    }

    @Test
    void anActionAndALookupCarryNoName() {
        String refs = refsOf("""
            @GraphAction public void publish(Doc doc) { }
            @GraphLookup public java.util.Optional<Doc> parent(Doc doc) { return java.util.Optional.empty(); }
            """);

        assertFalse(bodyOf(refs, new SimpleName("Publish")).contains(NAME.value()), refs);
        assertFalse(bodyOf(refs, new SimpleName("Parent")).contains(NAME.value()), refs);
    }

    @Test
    void aSymbolOfSeveralRolesCarriesOneNamePerRole() {
        String body = bodyOf(refsOf("""
            @GraphGuard public boolean approved(Doc doc) { return true; }
            @GraphCondition public boolean approved(Doc doc, int level) { return true; }
            """), APPROVED_SYMBOL);

        assertTrue(body.contains(constant(NameType.GUARD, GUARD_NAME, APPROVED_MEMBER)), body);
        assertTrue(body.contains(
                constant(NameType.CONDITION, new MemberName("CONDITION_NAME"), APPROVED_MEMBER)), body);
        assertFalse(body.contains(" NAME ="), body);
    }

    @Test
    void aGuardThatIsAlsoAnActionNamesItsRole() {
        String body = bodyOf(refsOf("""
            @GraphGuard public boolean approved(Doc doc) { return true; }
            @GraphAction public void approved(Doc doc, int level) { }
            """), APPROVED_SYMBOL);

        assertTrue(body.contains(constant(NameType.GUARD, GUARD_NAME, APPROVED_MEMBER)), body);
        assertFalse(body.contains(ACTION_NAME.value()), body);
        assertFalse(body.contains(" NAME ="), body);
    }

    /** Run and not only compiled: {@code equals} takes any object, so a constant of another type compiles too. */
    @Test
    void theNameFiltersATypedGuard() throws ReflectiveOperationException, IOException {
        SourceFiles.Compilation compilation = compile(APPROVED, usage("""
            public static boolean approves(java.util.Optional<io.github.graphmaquina.name.GuardName> guard) {
                return guard.filter(DocActionsRefs.Approved.NAME::equals).isPresent();
            }
            """));

        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        URL[] classes = {Folder.CLASSES.in(directory).toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(classes, getClass().getClassLoader())) {
            Method approves = loader.loadClass(Fx.USAGE.value()).getMethod("approves", Optional.class);
            assertEquals(true, approves.invoke(null, Optional.of(new GuardName("approved"))));
            assertEquals(false, approves.invoke(null, Optional.of(new GuardName("settled"))));
        }
    }

    @Test
    void theNameIsNoString() {
        SourceFiles.Compilation compilation = compile(APPROVED, usage("""
            String name() { return DocActionsRefs.Approved.NAME; }
            """));

        assertEquals(List.of(JavacCode.INCOMPATIBLE_TYPES), compilation.codes());
    }

    @Test
    void aGuardNamedStringStillCompiles() {
        SourceFiles.Compilation compilation = compile("""
            @GraphGuard public boolean string(Doc doc) { return true; }
            """, Map.of());

        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    @Test
    void aGuardNamedAsTheTypeOfItsNameStillCompiles() {
        SourceFiles.Compilation compilation = compile("""
            @GraphGuard public boolean guardName(Doc doc) { return true; }
            """, Map.of());

        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /** The type of the name of a role, as the generated source spells it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum NameType {

        GUARD("io.github.graphmaquina.name.GuardName"),
        HOOK("io.github.graphmaquina.name.HookName"),
        CONDITION("io.github.graphmaquina.name.ConditionName");

        private final String text;
    }

    /** The line that declares the constant {@code name} of the type {@code type}, which holds {@code member}. */
    private static String constant(NameType type, MemberName name, MemberName member) {
        return "public static final " + type.text + " " + name + " = new " + type.text + "(\"" + member + "\");";
    }

    private static Map<TypeName, String> usage(String members) {
        return Map.of(Fx.USAGE, """
            package fx;
            public class Usage {
            %s}
            """.formatted(members.indent(4)));
    }

    private String refsOf(String members) {
        return emit(members).stream().filter((GeneratedSource source) ->
                source.qualifiedName().equals(Fx.DOC_ACTIONS_REFS)).findFirst().orElseThrow().content();
    }

    private SourceFiles.Compilation compile(String members, Map<TypeName, String> usage) {
        List<GeneratedSource> emitted = emit(members);
        List<Path> files = new ArrayList<>(SourceFiles.write(Folder.SOURCES.in(directory), originals(members)));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), usage));
        for (GeneratedSource source : emitted) {
            Path file = SourceFiles.source(Folder.GENERATED.in(directory), source.qualifiedName());
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.content(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            files.add(file);
        }
        return SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
    }

    private List<GeneratedSource> emit(String members) {
        Path sources = Folder.SOURCES.in(directory);
        SourceFiles.write(sources, originals(members));
        GenerationModel model = Bootstrap.inspect(Requests.of(directory, sources, COMPILATION));
        return ApiEmitter.emit(model, COMPILATION);
    }

    private static Map<TypeName, String> originals(String members) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(Fx.DOC_STATUS, FxSources.DOC_STATUS);
        sources.put(Fx.DOC_TRANSITION, "package fx; public enum DocTransition { PUBLISH }");
        sources.put(Fx.DOC, "package fx; public class Doc { }");
        sources.put(Fx.DOCS, FxSources.DOCS);
        sources.put(Fx.DOC_ACTIONS, """
            package fx;
            import io.github.graphmaquina.annotation.*;
            public class DocActions {
            %s}
            """.formatted(members.indent(4)));
        return sources;
    }

    /** The text of the symbol type {@code name}, from its declaration to the closing brace of its own body. */
    private static String bodyOf(String refs, SimpleName name) {
        int start = refs.indexOf("public static final class " + name + " ");
        int end = refs.indexOf("\n    }\n", start);
        return refs.substring(start, end);
    }
}
