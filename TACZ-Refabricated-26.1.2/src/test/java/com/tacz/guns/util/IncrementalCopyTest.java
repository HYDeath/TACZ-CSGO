package com.tacz.guns.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IncrementalCopyTest {
    @Test
    void secondSyncSkipsUnchangedFiles(@TempDir Path root) throws Exception {
        Path manifest = root.resolve("manifest.tsv");
        Path target = root.resolve("pack");
        Map<String, IncrementalCopy.FileStamp> desired = Map.of(
                "a.txt", new IncrementalCopy.FileStamp(4, 11),
                "nested/b.txt", new IncrementalCopy.FileStamp(4, 22));

        IncrementalCopy.Result first = IncrementalCopy.sync(target, desired, this::open, manifest);
        assertEquals(2, first.copied());
        assertEquals(0, first.skipped());
        assertEquals("aaaa", Files.readString(target.resolve("a.txt")));

        IncrementalCopy.Result second = IncrementalCopy.sync(target, desired, relative -> {
            throw new AssertionError("unchanged file was reopened: " + relative);
        }, manifest);
        assertEquals(0, second.copied());
        assertEquals(2, second.skipped());
    }

    @Test
    void sizeMatchWithoutManifestSkipsRewriteAndChangedSizeCopies(@TempDir Path root) throws Exception {
        Path target = root.resolve("pack");
        Files.createDirectories(target);
        Files.writeString(target.resolve("keep.txt"), "same");
        Map<String, IncrementalCopy.FileStamp> desired = Map.of(
                "keep.txt", new IncrementalCopy.FileStamp(4, 1),
                "new.txt", new IncrementalCopy.FileStamp(3, 2));

        IncrementalCopy.Result result = IncrementalCopy.sync(target, desired, relative -> {
            assertEquals("new.txt", relative);
            return new ByteArrayInputStream("new".getBytes(StandardCharsets.UTF_8));
        }, root.resolve("missing-manifest.tsv"));
        assertEquals(1, result.copied());
        assertEquals(1, result.skipped());
        assertEquals("same", Files.readString(target.resolve("keep.txt")));
        assertTrue(Files.exists(target.resolve("new.txt")));
    }

    @Test
    void deletesFilesThatLeftTheSource(@TempDir Path root) throws Exception {
        Path target = root.resolve("pack");
        Files.createDirectories(target);
        Files.writeString(target.resolve("gone.txt"), "x");
        IncrementalCopy.Result result = IncrementalCopy.sync(target, Map.of(), relative -> null, root.resolve("m.tsv"));
        assertEquals(1, result.deleted());
        assertFalse(Files.exists(target.resolve("gone.txt")));
    }

    private ByteArrayInputStream open(String relative) {
        String text = relative.endsWith("b.txt") ? "bbbb" : "aaaa";
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
