package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Fixture sources kept as {@code .java} files under {@code src/test/resources}, one tree per scenario side, read into
 * the map {@link Compilation} takes. A source that lives in a file is written and read as the Java it is, and costs
 * the test that uses it no lines.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class FixtureSources {

    /** What the scenario of {@link #watchOwner()} answers when the watch ships the order with its second item. */
    static final String SHIPPED_WITH_THE_SECOND = "PAID SHIPPED";

    /** How the watch of {@link #watchOwner} finds the owner of an item. */
    static final String OWNER_LOOKUP = "ownerLookup = OrderLookupsRefs.OrderOf.class,";

    /** How a watch finds that owner through a property of the item instead. */
    static final String OWNER = "owner = ItemRefs.Order.class,";

    /** Where the scenario of {@link #watchOwner} passes the instance hosts its builder takes, none as written. */
    static final String HOSTS = "/* hosts */";

    /**
     * Every {@code .java} file under {@code root}, keyed by the type it declares, in a stable sorted order.
     */
    static Map<TypeName, String> read(Path root) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter((Path entry) -> entry.toString().endsWith(Compilation.SOURCE_SUFFIX))
                    .sorted().toList()) {
                sources.put(declaredAt(root.relativize(file)), Files.readString(file, StandardCharsets.UTF_8));
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return sources;
    }

    /**
     * The type that the {@code .java} file {@code relative}, a path below the root of its tree, declares: that path
     * without the extension and with {@code /} read as {@code .}.
     */
    static TypeName declaredAt(Path relative) {
        String name = relative.toString().replace(File.separatorChar, '.');
        return new TypeName(name.substring(0, name.length() - Compilation.SOURCE_SUFFIX.length()));
    }

    /** The shop whose orders watch their items. */
    static Map<TypeName, String> watchOwner() {
        return SourceTree.WATCH_OWNER.sources();
    }

    /** The line of {@code source}, counted from 1, on which {@code text}, which it has to contain, starts. */
    static long lineOf(String source, String text) {
        assertContains(source, text);
        return source.substring(0, source.indexOf(text)).split("\n", -1).length;
    }

    /** {@code text} with {@code replacement} in the place of {@code target}, which it has to contain. */
    static String replaced(String text, String target, String replacement) {
        assertContains(text, target);
        return text.replace(target, replacement);
    }

    private static void assertContains(String text, String target) {
        assertTrue(text.contains(target), () -> "the fixture no longer contains " + target);
    }
}
