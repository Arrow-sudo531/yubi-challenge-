package com.yubi.bond;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Enforces the 800-word limit on SUBMISSION.md as part of the build.
 * Counting rule matches {@code wc -w}: maximal runs of non-whitespace characters, whole file
 * (header included), so the check is conservative.
 */
class SubmissionWordCountTest {

    static final int WORD_LIMIT = 800;

    static int countWords(String text) {
        String trimmed = text.strip();
        return trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
    }

    @Test
    void countsLikeWc() {
        assertTrue(countWords("") == 0);
        assertTrue(countWords("  one\ttwo\n\nthree  ") == 3);
    }

    @Test
    void submissionIsWithinWordLimit() throws IOException {
        Path file = Path.of(System.getProperty("project.basedir", "."), "SUBMISSION.md");
        assertTrue(Files.isRegularFile(file), "SUBMISSION.md not found at " + file.toAbsolutePath());
        int words = countWords(Files.readString(file, StandardCharsets.UTF_8));
        System.out.println("SUBMISSION.md word count: " + words + " / " + WORD_LIMIT);
        assertTrue(words <= WORD_LIMIT, "SUBMISSION.md has " + words + " words; limit is " + WORD_LIMIT);
    }
}
