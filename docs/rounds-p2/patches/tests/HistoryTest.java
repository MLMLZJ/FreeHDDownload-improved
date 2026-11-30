package cn.dousave.desktop;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Offline checks for the extracted history list. */
public final class HistoryTest {
    public static void main(String[] arguments) throws Exception {
        Path directory = Paths.get(arguments[0], "history");
        Files.createDirectories(directory);
        HistoryStore store = new HistoryStore(directory);
        store.load();
        check(store.size() == 0, "Missing file starts empty");

        store.add("first", directory.resolve("a.mp4"));
        store.add("second", directory.resolve("b.mp4"));
        check(store.size() == 2, "Adds newest first");
        check(store.row(0).startsWith("second") && store.row(1).startsWith("first"), "Newest entry is on top");
        check(store.pathAt(0).getFileName().toString().equals("b.mp4"), "Path lookup matches the row");

        store.add("first-again", directory.resolve("a.mp4"));
        check(store.size() == 2, "Same path is de-duplicated");
        check(store.row(0).startsWith("first-again"), "Re-added path moves to the top");

        HistoryStore reopened = new HistoryStore(directory);
        reopened.load();
        check(reopened.size() == 2 && reopened.row(0).startsWith("first-again"), "Survives a reopen");

        for (int index = 0; index < 60; index++) {
            store.add("item" + index, directory.resolve("f" + index + ".mp4"));
        }
        check(store.size() == HistoryStore.CAPACITY, "Caps the list at " + HistoryStore.CAPACITY);
        check(store.row(0).startsWith("item59"), "Keeps the newest entry at the cap");

        store.clear();
        check(store.size() == 0, "Clear empties the list");
        HistoryStore afterClear = new HistoryStore(directory);
        afterClear.load();
        check(afterClear.size() == 0, "Clear is persisted");

        Files.write(directory.resolve("history.json"), "{not json".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        HistoryStore corrupt = new HistoryStore(directory);
        boolean threw = false;
        try {
            corrupt.load();
        } catch (Exception expected) {
            threw = true;
        }
        check(threw, "Corrupt history is reported to the caller instead of crashing");
        System.out.println("History checks passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
