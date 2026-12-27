package consumer;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A Gradle project that a test writes in {@code directory} from the pages of the guide, and builds against the locally
 * staged artifacts.
 */
record GuideProject(Path directory) {

    /** The page {@code name} of the guide, from the directory that the build names. */
    static List<String> page(String name) throws IOException {
        return MarkdownPage.read(Path.of(PublishedProperty.DOCS_PATH.value()), name);
    }

    /** The page with the sources and the test dependencies of the quickstart. */
    static List<String> quickstart() throws IOException {
        return page("quickstart.md");
    }

    /**
     * Writes the installation page's settings and build scripts, the build script followed by the quickstart's test
     * dependencies, and {@code gradle.properties} with the staged version.
     */
    void writeBuildScripts() throws IOException {
        List<String> installation = page("installation.md");
        String repository = Path.of(PublishedProperty.ARTIFACT_REPOSITORY.value()).toUri().toASCIIString();
        String settings = fenceAfter(installation, "### settings.gradle.kts", Language.KOTLIN)
                .replace("mavenCentral()", "maven { url = uri(\"" + repository + "\") }\n        mavenCentral()");
        Files.writeString(directory.resolve("settings.gradle.kts"), settings, UTF_8);
        Files.writeString(directory.resolve("gradle.properties"),
                "graphmaquinaVersion=" + PublishedProperty.ARTIFACT_VERSION.value() + "\n", UTF_8);
        String build = fenceAfter(installation, "### build.gradle.kts", Language.KOTLIN);
        String testDependencies = fenceAfter(quickstart(), "## Test your machines", Language.KOTLIN);
        Files.writeString(directory.resolve("build.gradle.kts"), build + "\n" + testDependencies, UTF_8);
    }

    /** Starts the build of {@code tasks} offline, with the JDK of the tests; its output goes to {@link #transcript}. */
    Process start(String... tasks) throws IOException {
        List<String> command = new ArrayList<>(List.of(PublishedProperty.GRADLE_EXECUTABLE.value(), "--no-daemon",
                "--offline", "--console=plain", "--max-workers=2"));
        command.addAll(List.of(tasks));
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(transcript().toFile());
        ChildProcesses.useTheJdkOfTheTests(builder);
        return builder.start();
    }

    /** What the build printed. */
    Path transcript() {
        return directory.resolve("gradle-output.txt");
    }

    /**
     * Returns the content of the first fence whose first info word is {@code language}, in the section that the first
     * line equal to {@code context} outside any fence opens. The section runs until the next line outside a fence
     * that starts with {@code #}, of any heading level, or until the end of the page. A fence of another language is
     * skipped up to its own closing line. Each content line is returned as written, followed by a newline. Fails
     * when no line outside a fence equals the context, when the section holds no such fence, or when that fence is
     * never closed.
     */
    static String fenceAfter(List<String> lines, String context, Language language) {
        int section = MarkdownPage.lineAfter(lines, context);
        assertTrue(section >= 0, "guide context missing: " + context);
        MarkdownPage.Block block = MarkdownPage.blocksFrom(lines, section, (String line) -> line.startsWith("#"),
                language).stream().findFirst().orElse(null);
        assertNotNull(block, "guide source missing in section: " + context);
        assertTrue(block.closed(), "guide source not closed after: " + context);
        return block.content();
    }
}
