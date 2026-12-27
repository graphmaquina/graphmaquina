package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Executes the Gradle and Ticket sources of the guide against locally staged Maven artifacts. The Gradle scripts come
 * from the {@code installation.md} page and the Ticket sources, test and test dependencies from {@code quickstart.md},
 * both in the directory the {@code docsPath} system property names, which the build points at {@code docs}. The
 * settings script gets the staged repository in front of every {@code mavenCentral()}, the build script is followed by
 * the quickstart's test dependencies and {@code gradle.properties} is written with the staged version; every other
 * source is copied from its fence as written.
 */
class ReadmeQuickstartTest {

    @Test
    void documentedTicketQuickstartCompilesAndRunsItsJUnitTest(@TempDir Path project) throws Exception {
        List<String> quickstart = page("quickstart.md");
        writeBuildScripts(project, page("installation.md"), quickstart);

        Path mainSources = Files.createDirectories(project.resolve("src/main/java/com/example/tickets"));
        for (String file : List.of("TicketState.java", "TicketTransition.java", "Ticket.java",
                "TicketActions.java", "Tickets.java", "TicketMachines.java", "App.java")) {
            Files.writeString(mainSources.resolve(file), fenceAfter(quickstart, "## " + file, Language.JAVA));
        }
        Path testSources = Files.createDirectories(project.resolve("src/test/java/com/example/tickets"));
        Files.writeString(testSources.resolve("TicketsTest.java"),
                fenceAfter(quickstart, "Create `src/test/java/com/example/tickets/TicketsTest.java`:", Language.JAVA));

        Path transcript = project.resolve("gradle-output.txt");
        ProcessBuilder builder = new ProcessBuilder(
                PublishedProperty.GRADLE_EXECUTABLE.value(), "--no-daemon", "--offline",
                "--console=plain", "--max-workers=2", "test", "run")
                .directory(project.toFile()).redirectErrorStream(true).redirectOutput(transcript.toFile());
        ChildProcesses.useTheJdkOfTheTests(builder);
        Process process = builder.start();
        try {
            assertTrue(process.waitFor(3, TimeUnit.MINUTES),
                    () -> "README consumer timed out; transcript: " + transcript);
            String output = Files.readString(transcript);
            assertEquals(0, process.exitValue(), output);
            assertTrue(output.lines().anyMatch((String line) -> line.equals("> Task :test")), output);
            assertTrue(output.contains("All ticket scenarios passed."), output);
            assertTicketTestResult(project.resolve(
                    "build/test-results/test/TEST-com.example.tickets.TicketsTest.xml"));
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                assertTrue(process.waitFor(10, TimeUnit.SECONDS), "README consumer did not stop after termination");
                System.out.println(Files.readString(transcript));
            }
        }
    }

    /**
     * Writes the installation page's settings and build scripts, the build script followed by the quickstart's test
     * dependencies, and {@code gradle.properties} with the staged version.
     */
    private static void writeBuildScripts(Path project, List<String> installation, List<String> quickstart)
            throws IOException {
        String repository = Path.of(PublishedProperty.ARTIFACT_REPOSITORY.value()).toUri().toASCIIString();
        String settings = fenceAfter(installation, "### settings.gradle.kts", Language.KOTLIN)
                .replace("mavenCentral()", "maven { url = uri(\"" + repository + "\") }\n        mavenCentral()");
        Files.writeString(project.resolve("settings.gradle.kts"), settings);
        Files.writeString(project.resolve("gradle.properties"),
                "graphmaquinaVersion=" + PublishedProperty.ARTIFACT_VERSION.value() + "\n");
        String build = fenceAfter(installation, "### build.gradle.kts", Language.KOTLIN);
        String testDependencies = fenceAfter(quickstart, "## Test your machines", Language.KOTLIN);
        Files.writeString(project.resolve("build.gradle.kts"), build + "\n" + testDependencies);
    }

    /** Reads the guide's page {@code name} from the directory the {@code docsPath} property names. */
    private static List<String> page(String name) throws IOException {
        return MarkdownPage.read(Path.of(PublishedProperty.DOCS_PATH.value()), name);
    }

    private static void assertTicketTestResult(Path report) throws Exception {
        assertTrue(Files.isRegularFile(report), "Ticket JUnit report was not created: " + report);
        Element suite = XmlFile.root(report);
        assertEquals("testsuite", suite.getTagName());
        assertEquals("com.example.tickets.TicketsTest", suite.getAttribute("name"));
        assertEquals("1", suite.getAttribute("tests"));
        for (String attribute : List.of("failures", "errors", "skipped")) {
            assertEquals("0", suite.getAttribute(attribute), "unexpected " + attribute + " in " + report);
        }
        NodeList cases = suite.getElementsByTagName("testcase");
        assertEquals(1, cases.getLength());
        Element test = (Element) cases.item(0);
        assertEquals("com.example.tickets.TicketsTest", test.getAttribute("classname"));
        assertEquals("aDomainFailureCommitsItsDeclaredFailureState()", test.getAttribute("name"));
    }

    /**
     * Returns the content of the first fence whose first info word is {@code language}, in the section that the first
     * line equal to {@code context} outside any fence opens. The section runs until the next line outside a fence
     * that starts with {@code #}, of any heading level, or until the end of the page. A fence of another language is
     * skipped up to its own closing line. Each content line is returned as written, followed by a newline. Fails
     * when no line outside a fence equals the context, when the section holds no such fence, or when that fence is
     * never closed.
     */
    private static String fenceAfter(List<String> lines, String context, Language language) {
        int section = MarkdownPage.lineAfter(lines, context);
        assertTrue(section >= 0, "README context missing: " + context);
        MarkdownPage.Block block = MarkdownPage.blocksFrom(lines, section, (String line) -> line.startsWith("#"),
                language).stream().findFirst().orElse(null);
        assertNotNull(block, "README source missing in section: " + context);
        assertTrue(block.closed(), "README source not closed after: " + context);
        return block.content();
    }
}
