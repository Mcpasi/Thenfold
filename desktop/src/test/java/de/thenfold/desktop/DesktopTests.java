package de.thenfold.desktop;

import de.thenfold.desktop.io.DataTests;
import de.thenfold.desktop.ui.ViewTests;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

public final class DesktopTests {
    private static int passed;

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("thenfold-desktop-tests-");
        try {
            DataTests.run(root);
            ViewTests.run(root);
            System.out.println("Desktop tests passed: " + passed);
        } finally {
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) {
                    Files.delete(path);
                }
            }
        }
    }

    public static void test(String name, Test test) throws Exception {
        try {
            test.run();
        } catch (Exception | AssertionError error) {
            throw new AssertionError("Failed: " + name, error);
        }
        passed++;
        System.out.println("PASS: " + name);
    }

    public static void check(boolean condition, String reason) {
        if (!condition) {
            throw new AssertionError(reason);
        }
    }

    public interface Test {
        void run() throws Exception;
    }
}
