package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.ModuleName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A compilation that is a named module and reads, with {@code --add-reads}, the machines its class path publishes. */
class ModularConsumerTest {

    private static final ModuleName CONSUMER = new ModuleName("consumer");

    @TempDir
    Path directory;

    /**
     * A jar of the class path publishes the machine {@code mid.Pages} over enums of its package {@code shop}, beside a
     * class {@code shop} of the unnamed package. The consumer's module has a package {@code shop} of its own, which
     * holds none of those enums: the machine's enums are still the ones of the jar, so its index is not stale.
     */
    @Test
    void anEnumOfTheClassPathIsFoundThoughTheModuleHasAPackageOfItsName() throws IOException {
        Path jar = PublishedJars.publish(producer(), directory.resolve(PublishedJars.PRODUCER),
                UnaryOperator.identity());
        Map<TypeName, String> consumer = TypedFixtures.minimal();
        consumer.put(new TypeName("module-info"), "module " + CONSUMER + " { requires java.compiler; }\n");
        // The package fx of the module hides the one of the class path, which holds the reasons of the other fixtures.
        consumer.put(new TypeName("fx.Refusal"), """
                package fx;
                public enum Refusal implements io.github.graphmaquina.api.RejectionReason {
                    PUBLISH_BEFORE_FINISHING;
                    @Override public String text() { return "publish before finishing"; }
                }
                """);
        consumer.put(new TypeName("shop.Own"), "package shop;\npublic final class Own { }\n");

        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(consumer, List.of(jar)),
                List.of("--add-reads", CONSUMER + "=ALL-UNNAMED"));

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    private static Map<TypeName, String> producer() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(UnnamedTypes.SHOP, "public final class shop {\n    private shop() { }\n}\n");
        sources.put(new TypeName("shop.PageStatus"), "package shop;\npublic enum PageStatus { OPEN, DONE }\n");
        sources.put(new TypeName("shop.PageTransition"), "package shop;\npublic enum PageTransition { FINISH }\n");
        sources.put(new TypeName("shop.Page"), """
                package shop;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Page {
                    @GraphProperty private PageStatus status = PageStatus.OPEN;
                    @GraphProperty public String id() { return "page"; }
                    public PageStatus status() { return status; }
                    public void status(PageStatus value) { status = value; }
                }
                """);
        sources.put(new TypeName("mid.Pages"), """
                package mid;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import shop.Page;
                import shop.PageRefs;
                import shop.PageStatus;
                import shop.PageTransition;
                @GenerateGraphApi(reasons = fx.Refusal.class)
                @PagesGraph.Definition(initial = PageStatus.OPEN, terminals = PageStatus.DONE,
                        state = PageRefs.Status.class, id = PageRefs.Id.class)
                @PagesGraph.StatePolicy(state = PageStatus.OPEN, otherwise = fx.Refusal.PAGE_FINISHED)
                @PagesGraph.Transition(id = PageTransition.FINISH, from = PageStatus.OPEN, to = PageStatus.DONE)
                public interface Pages extends Machine<Page, PageStatus, PageTransition> { }
                """);
        return sources;
    }
}
