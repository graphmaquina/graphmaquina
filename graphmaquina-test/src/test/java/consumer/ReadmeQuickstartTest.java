package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void documentedTicketQuickstartCompilesAndRunsItsJUnitTest(@TempDir Path directory) throws Exception {
        GuideProject project = new GuideProject(directory);
        List<String> quickstart = GuidePage.QUICKSTART.lines();
        project.writeBuildScripts();

        Path mainSources = Files.createDirectories(directory.resolve("src/main/java/com/example/tickets"));
        for (String file : List.of("TicketState.java", "TicketTransition.java", "Ticket.java",
                "TicketActions.java", "Tickets.java", "TicketMachines.java", "App.java")) {
            Files.writeString(mainSources.resolve(file),
                    GuideProject.fenceAfter(quickstart, "## " + file, Language.JAVA));
        }
        Path testSources = Files.createDirectories(directory.resolve("src/test/java/com/example/tickets"));
        Files.writeString(testSources.resolve("TicketsTest.java"),
                GuideProject.fenceAfter(quickstart,
                        "Create `src/test/java/com/example/tickets/TicketsTest.java`:", Language.JAVA));

        Path transcript = project.transcript();
        Process process = project.start("test", "run");
        try {
            assertTrue(process.waitFor(3, TimeUnit.MINUTES),
                    () -> "README consumer timed out; transcript: " + transcript);
            String output = Files.readString(transcript);
            assertEquals(0, process.exitValue(), output);
            assertTrue(output.lines().toList().contains("> Task :test"), output);
            assertTrue(output.contains("All ticket scenarios passed."), output);
            assertTicketTestResult(directory.resolve(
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
}
