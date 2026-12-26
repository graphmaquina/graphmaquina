package io.github.graphmaquina.fray;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;
import org.opentest4j.AssertionFailedError;
import org.pastalab.fray.runtime.DeadlockException;

/** Proves that a green run means something: under this very setup Fray finds every bug of {@link SeededBugs}. */
@Tag("FrayTest")
class DetectorTest {

    @Test
    void everySeededBugIsFound() {
        Map<String, Class<?>> found = EngineTestKit.engine("junit-jupiter").selectors(selectClass(SeededBugs.class))
                .execute().testEvents().failed().stream()
                .collect(Collectors.toMap(DetectorTest::seededBug, DetectorTest::failure));
        assertEquals(Map.of("lostUpdate", AssertionFailedError.class, "deadlock", DeadlockException.class,
                "failureOnAnotherThread", AssertionFailedError.class), found);
    }

    private static String seededBug(Event failed) {
        String container = failed.getTestDescriptor().getParent().orElseThrow().getLegacyReportingName();
        return container.substring(0, container.indexOf('('));
    }

    private static Class<?> failure(Event failed) {
        return failed.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow().getClass();
    }
}
