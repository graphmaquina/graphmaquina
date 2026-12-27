package consumer;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.RequiredArgsConstructor;

/** The pages of the guide that the tests read, each by its file in the directory that the build names. */
@RequiredArgsConstructor
enum GuidePage {

    /** The build scripts of a new project. */
    INSTALLATION("installation.md"),
    /** The sources and the test dependencies of the quickstart. */
    QUICKSTART("quickstart.md"),
    OUTCOMES("outcomes.md"),
    ASYNC("async.md"),
    COMMIT_AND_PERSISTENCE("commit-and-persistence.md"),
    ACTIONS_AND_FAILURES("actions-and-failures.md"),
    COMPOSITION("composition.md"),
    CALL_FLOW("call-flow.md"),
    ELIGIBILITY("eligibility.md"),
    TESTING_ADVANCED("testing-advanced.md"),
    /** The concepts of the migration, which hold no Java block. */
    MIGRATE_FROM_ANOTHER_LIBRARY("migrate-from-another-library.md"),
    MIGRATION_PATTERNS("migration-patterns.md");

    private final String fileName;

    /** The page as the guide has it, line by line. */
    List<String> lines() throws IOException {
        return Files.readAllLines(Path.of(PublishedProperty.DOCS_PATH.value()).resolve(fileName), UTF_8);
    }
}
