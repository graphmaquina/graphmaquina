package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies what {@link CaseFolding#folds} answers for a volume that tells names apart by case, whatever the volume
 * running the tests does: the file system of a zip file is always such a volume.
 */
class CaseFoldingTest {

    @TempDir
    Path directory;

    private FileSystem caseSensitive;

    @BeforeEach
    void createVolume() throws IOException {
        caseSensitive = FileSystems.newFileSystem(directory.resolve("volume.zip"), Map.of("create", "true"));
    }

    @AfterEach
    void closeVolume() throws IOException {
        caseSensitive.close();
    }

    @Test
    void aVolumeWhereTheOtherCaseIsMissingOrIsAnotherDirectoryDoesNotFold() throws IOException {
        Path docs = Files.createDirectory(caseSensitive.getPath("/docs"));

        assertFalse(CaseFolding.folds(docs));
        assertFalse(CaseFolding.folds(docs.resolve("missing")));

        Files.createDirectory(caseSensitive.getPath("/Docs"));
        assertFalse(CaseFolding.folds(docs));
    }

    /** A digit has no other case, so the letter after it is the one looked up in the other case. */
    @Test
    void aNameIsProbedByItsFirstLetterThatHasAnotherCase() throws IOException {
        assertFalse(CaseFolding.folds(Files.createDirectory(caseSensitive.getPath("/1st"))));
    }

    @Test
    void aNameWithoutLettersLeavesTheAnswerToTheDirectoriesAboveIt() throws IOException {
        Path year = Files.createDirectories(caseSensitive.getPath("/docs/2026"));

        assertFalse(CaseFolding.folds(year));
        assertFalse(CaseFolding.folds(Files.createDirectory(caseSensitive.getPath("/2026"))));
    }
}
