package cn.dousave.desktop;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The "recent downloads" list. Kept apart from the window so persistence and ordering are
 * testable without a UI, and so the Swing class stops owning file format details.
 *
 * <p>Capacity and the atomic-write trick (temporary file + move) match the original behavior.
 */
final class HistoryStore {
    static final int CAPACITY = 50;
    private final Path file;
    private final Path temporary;
    private JSONArray entries = new JSONArray();

    HistoryStore(Path dataDirectory) {
        this.file = dataDirectory.resolve("history.json");
        this.temporary = dataDirectory.resolve("history.tmp");
    }

    /** Reads the list; a missing or corrupt file simply starts empty. */
    void load() throws IOException {
        if (!Files.exists(file)) {
            entries = new JSONArray();
            return;
        }
        entries = new JSONArray(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    void clear() throws IOException {
        entries = new JSONArray();
        save();
    }

    /** Newest first, capped at {@link #CAPACITY}; same title/path entry is de-duplicated. */
    void add(String title, Path path) throws IOException {
        String location = path.toAbsolutePath().toString();
        JSONArray updated = new JSONArray();
        updated.put(new JSONObject().put("title", title).put("path", location));
        for (int index = 0; index < Math.min(entries.length(), CAPACITY - 1); index++) {
            JSONObject item = entries.optJSONObject(index);
            if (item != null && !location.equals(item.optString("path"))) {
                updated.put(item);
            }
        }
        entries = updated;
        save();
    }

    int size() {
        return entries.length();
    }

    /** Display row for the list, or null when the index is out of range. */
    String row(int index) {
        JSONObject item = entries.optJSONObject(index);
        if (item == null) {
            return null;
        }
        return item.optString("title").replace('\n', ' ') + "  ·  " + item.optString("path");
    }

    Path pathAt(int index) {
        JSONObject item = entries.optJSONObject(index);
        if (item == null) {
            return null;
        }
        return java.nio.file.Paths.get(item.getString("path"));
    }

    private void save() throws IOException {
        Files.write(temporary, entries.toString(2).getBytes(StandardCharsets.UTF_8));
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
