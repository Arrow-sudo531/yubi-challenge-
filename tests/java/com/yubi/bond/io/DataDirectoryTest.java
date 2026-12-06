package com.yubi.bond.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code run --data DIR} on folders that do not use the sample file names. */
class DataDirectoryTest {

    static final Path SAMPLE = Path.of(System.getProperty("project.basedir", ".")).resolve("data");

    static void copy(String from, Path to) throws IOException {
        Files.copy(SAMPLE.resolve(from), to);
    }

    @Test
    void sampleFolderUsesStandardNames() {
        DataDirectory.Found f = DataDirectory.scan(SAMPLE);
        assertEquals("bonds.csv", f.bonds().getFileName().toString());
        assertEquals("calendars.json", f.calendars().getFileName().toString());
        assertEquals("market.json", f.market().getFileName().toString());
        assertEquals("demand.csv", f.demand().getFileName().toString());
        assertEquals(List.of(), f.notes());
    }

    @Test
    void otherNamesAreDetectedFromContent(@TempDir Path dir) throws IOException {
        copy("bonds.csv", dir.resolve("Term Sheets 2026.csv"));
        copy("calendars.json", dir.resolve("holidays.json"));
        copy("market.json", dir.resolve("curve_snapshot.json"));
        Files.writeString(dir.resolve("sales.csv"), "Date,Unit Price,Units Sold\n2026-01-01,100,50\n"
                + "2026-01-02,110,44\n2026-01-03,95,57\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("notes.txt"), "not an input", StandardCharsets.UTF_8);
        DataDirectory.Found f = DataDirectory.scan(dir);
        assertEquals("Term Sheets 2026.csv", f.bonds().getFileName().toString());
        assertEquals("holidays.json", f.calendars().getFileName().toString());
        assertEquals("curve_snapshot.json", f.market().getFileName().toString());
        assertEquals("sales.csv", f.demand().getFileName().toString());
        assertEquals(4, f.notes().size());

        DemandReader.Demand d = DemandReader.read(InputFile.read(f.demand()));
        assertEquals(3, d.observations().size());
        assertEquals(110.0, d.observations().get(1).price());
        assertEquals(44.0, d.observations().get(1).quantity());
        assertTrue(d.notes().contains("reader: column 'date' ignored"), d.notes().toString());
    }

    @Test
    void standardNameWinsAndTwoCandidatesAreAnError(@TempDir Path dir) throws IOException {
        copy("bonds.csv", dir.resolve("bonds.csv"));
        copy("bonds.csv", dir.resolve("old_bonds.csv"));
        DataDirectory.Found f = DataDirectory.scan(dir);
        assertEquals("bonds.csv", f.bonds().getFileName().toString());
        assertNull(f.market());

        Files.delete(dir.resolve("bonds.csv"));
        copy("bonds.csv", dir.resolve("new_bonds.csv"));
        InputFormatException e = assertThrows(InputFormatException.class, () -> DataDirectory.scan(dir));
        assertTrue(e.getMessage().contains("new_bonds.csv") && e.getMessage().contains("old_bonds.csv"), e.getMessage());
    }

    @Test
    void folderWithoutTermSheetsIsAnInputError(@TempDir Path dir) throws IOException {
        copy("demand.csv", dir.resolve("demand.csv"));
        assertThrows(InputFormatException.class, () -> DataDirectory.scan(dir));
        assertThrows(InputFormatException.class, () -> DataDirectory.scan(dir.resolve("missing")));
    }
}
