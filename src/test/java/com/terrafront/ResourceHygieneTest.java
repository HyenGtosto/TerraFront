package com.terrafront;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards against uppercase ResourceLocation paths, shipped .bbmodel files, and corrupt .nbt structures.
 */
class ResourceHygieneTest {

    private static final Pattern LOWERCASE_PATH = Pattern.compile("^[a-z0-9_./-]+$");
    private static final Path RESOURCES_ROOT = Path.of("src/main/resources");
    private static final Path ASSETS_ROOT = RESOURCES_ROOT.resolve("assets/terrafront");
    private static final Path DATA_ROOT = RESOURCES_ROOT.resolve("data/terrafront");
    private static final Path STRUCTURE_ROOT = DATA_ROOT.resolve("structure");

    @Test
    void allResourcePathsAreStrictlyLowercase() throws IOException {
        List<String> invalidPaths = new ArrayList<>();
        for (Path root : List.of(ASSETS_ROOT, DATA_ROOT)) {
            assertTrue(Files.isDirectory(root), "Missing resource root: " + root);
            try (Stream<Path> walk = Files.walk(root)) {
                walk.filter(Files::isRegularFile).forEach(path -> {
                    String rel = root.relativize(path).toString().replace('\\', '/');
                    if (!LOWERCASE_PATH.matcher(rel).matches()) {
                        invalidPaths.add(root + "/" + rel);
                    }
                });
            }
        }
        assertTrue(invalidPaths.isEmpty(), "Non-lowercase resource paths found: " + invalidPaths);
    }

    @Test
    void noBlockbenchSourceFilesInsideResources() throws IOException {
        List<String> bbmodels = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(RESOURCES_ROOT)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".bbmodel"))
                    .forEach(p -> bbmodels.add(RESOURCES_ROOT.relativize(p).toString().replace('\\', '/')));
        }
        assertTrue(bbmodels.isEmpty(), "Blockbench .bbmodel files should live in art/, not src/main/resources/: " + bbmodels);
    }

    @Test
    void allStructureNbtFilesParseCleanly() throws IOException {
        assertTrue(Files.isDirectory(STRUCTURE_ROOT), "Missing structure folder: " + STRUCTURE_ROOT);
        List<Path> nbtFiles;
        try (Stream<Path> walk = Files.walk(STRUCTURE_ROOT)) {
            nbtFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".nbt"))
                    .toList();
        }
        assertFalse(nbtFiles.isEmpty(), "Expected at least one .nbt structure file under " + STRUCTURE_ROOT);

        for (Path nbtPath : nbtFiles) {
            CompoundTag tag = NbtIo.readCompressed(nbtPath, NbtAccounter.unlimitedHeap());
            assertFalse(tag.isEmpty(), "Structure NBT parsed to empty tag: " + nbtPath);
            assertTrue(tag.contains("palette") && tag.contains("blocks"),
                    "Structure NBT missing palette/blocks tags: " + nbtPath);
            assertFalse(tag.toString().toLowerCase(java.util.Locale.ROOT).contains("warfront"),
                    "Structure NBT still contains legacy 'warfront' reference: " + nbtPath);
        }
    }
}
