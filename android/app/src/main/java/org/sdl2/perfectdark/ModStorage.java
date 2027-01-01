package org.sdl2.perfectdark;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Imports SAF trees into private snapshots usable by the C filesystem.
 *
 * Several mods can be installed at once. Each import stays as its own
 * snapshot; the enabled ones are copied into one merged directory, in list
 * order, which is what the game is started with. Disabling a mod rebuilds
 * the merged directory without it.
 */
final class ModStorage {
    private static final String PREFS = "mods";
    private static final String ACTIVE = "active";
    private static final String LABEL = "label";
    private static final String IDS = "ids";
    private static final String ENABLED = "enabled";
    private static final String MERGED = "merged";
    private static final String LABEL_PREFIX = "label_";
    private static final long MAX_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int MAX_ENTRIES = 20000;
    private static final int MAX_DEPTH = 32;

    private ModStorage() {}

    /** One installed mod: its snapshot directory, label and enabled state. */
    static final class ModEntry {
        final String id;
        final String label;
        final boolean enabled;

        ModEntry(String id, String label, boolean enabled) {
            this.id = id;
            this.label = label;
            this.enabled = enabled;
        }
    }

    static File activeDirectory(Context context) {
        SharedPreferences prefs = preferences(context);
        File merged = validatedDirectory(context, prefs.getString(MERGED, ""));
        if (merged != null) return merged;
        // Before the first rebuild after upgrading, the old single selection
        // is still the active one.
        return validatedDirectory(context, prefs.getString(ACTIVE, ""));
    }

    static File validatedDirectory(Context context, String name) {
        if (name == null || !name.matches("mod-[a-f0-9-]+")) return null;
        File dir = new File(root(context), name);
        return dir.isDirectory() ? dir : null;
    }

    static String activeLabel(Context context) {
        List<ModEntry> enabled = new ArrayList<>();
        for (ModEntry entry : listMods(context)) {
            if (entry.enabled) enabled.add(entry);
        }
        if (enabled.isEmpty()) {
            return preferences(context).getString(LABEL, "Imported mod");
        }
        if (enabled.size() == 1) return enabled.get(0).label;
        return enabled.get(0).label + " +" + (enabled.size() - 1) + " more";
    }

    /** Disables every mod. Kept for the test runners. */
    static synchronized boolean disable(Context context) {
        try {
            String oldMerged = preferences(context).getString(MERGED, "");
            buildMerged(context, listMods(context), new HashSet<>());
            preferences(context).edit()
                    .putString(ENABLED, "")
                    .remove(MERGED)
                    .remove(ACTIVE)
                    .remove(LABEL)
                    .commit();
            deleteSnapshot(root(context), new File(root(context), oldMerged));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static synchronized List<ModEntry> listMods(Context context) {
        SharedPreferences prefs = preferences(context);
        List<String> ids = split(prefs.getString(IDS, ""));
        if (ids.isEmpty()) {
            // Migrate the old single-selection layout.
            String legacy = prefs.getString(ACTIVE, "");
            if (validatedDirectory(context, legacy) != null) {
                prefs.edit()
                        .putString(IDS, legacy)
                        .putString(ENABLED, legacy)
                        .putString(LABEL_PREFIX + legacy,
                                prefs.getString(LABEL, "Imported mod"))
                        .commit();
                ids.add(legacy);
            }
        }
        Set<String> enabled = new HashSet<>(split(prefs.getString(ENABLED, "")));
        List<ModEntry> result = new ArrayList<>();
        for (String id : ids) {
            if (validatedDirectory(context, id) == null) continue;
            result.add(new ModEntry(id,
                    prefs.getString(LABEL_PREFIX + id, "Imported mod"),
                    enabled.contains(id)));
        }
        return result;
    }

    /** Enables or disables one mod, then rebuilds the merged directory. */
    static synchronized boolean setEnabled(Context context, String id, boolean on) {
        List<ModEntry> mods = listMods(context);
        Set<String> enabled = new HashSet<>();
        for (ModEntry entry : mods) {
            if (entry.enabled || (on && entry.id.equals(id))) {
                if (!on && entry.id.equals(id)) continue;
                enabled.add(entry.id);
            }
        }
        return rebuild(context, mods, enabled);
    }

    /** Removes one mod entirely, then rebuilds the merged directory. */
    static synchronized boolean removeMod(Context context, String id) {
        List<ModEntry> mods = listMods(context);
        List<ModEntry> kept = new ArrayList<>();
        Set<String> enabled = new HashSet<>();
        for (ModEntry entry : mods) {
            if (entry.id.equals(id)) continue;
            kept.add(entry);
            if (entry.enabled) enabled.add(entry.id);
        }
        if (!rebuild(context, kept, enabled)) return false;
        SharedPreferences.Editor editor = preferences(context).edit()
                .putString(IDS, joinIds(kept))
                .remove(LABEL_PREFIX + id);
        for (ModEntry entry : kept) {
            editor.putString(LABEL_PREFIX + entry.id, entry.label);
        }
        editor.commit();
        File dir = validatedDirectory(context, id);
        if (dir != null) deleteSnapshot(root(context), dir);
        return true;
    }

    /**
     * Builds the merged directory for the given enabled set and makes it the
     * active one. The preference lists are the caller's to commit, except
     * for the enabled set itself, which is written here.
     */
    private static boolean rebuild(Context context, List<ModEntry> mods,
                                   Set<String> enabled) {
        try {
            String oldMerged = preferences(context).getString(MERGED, "");
            String merged = buildMerged(context, mods, enabled);
            SharedPreferences.Editor editor = preferences(context).edit()
                    .putString(ENABLED, joinIdList(enabledIdsInOrder(mods, enabled)))
                    .remove(ACTIVE)
                    .remove(LABEL);
            if (merged != null) {
                editor.putString(MERGED, merged);
            } else {
                editor.remove(MERGED);
            }
            if (!editor.commit()) return false;
            if (oldMerged != null && !oldMerged.isEmpty() && !oldMerged.equals(merged)) {
                deleteSnapshot(root(context), new File(root(context), oldMerged));
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static List<String> enabledIdsInOrder(List<ModEntry> mods, Set<String> enabled) {
        List<String> result = new ArrayList<>();
        for (ModEntry entry : mods) {
            if (enabled.contains(entry.id)) result.add(entry.id);
        }
        return result;
    }

    private static List<String> split(String value) {
        List<String> result = new ArrayList<>();
        if (value == null || value.isEmpty()) return result;
        for (String part : value.split(",")) {
            if (!part.isEmpty()) result.add(part);
        }
        return result;
    }

    private static String joinIds(List<ModEntry> mods) {
        StringBuilder out = new StringBuilder();
        for (ModEntry entry : mods) {
            if (out.length() > 0) out.append(',');
            out.append(entry.id);
        }
        return out.toString();
    }

    private static String joinIdList(List<String> ids) {
        StringBuilder out = new StringBuilder();
        for (String id : ids) {
            if (out.length() > 0) out.append(',');
            out.append(id);
        }
        return out.toString();
    }

    /**
     * Copies the enabled snapshots into a fresh directory, in list order.
     * Later mods overwrite earlier ones. Returns its name, or null when
     * nothing is enabled.
     */
    private static String buildMerged(Context context, List<ModEntry> mods,
                                        Set<String> enabled) throws IOException {
        List<ModEntry> active = new ArrayList<>();
        for (ModEntry entry : mods) {
            if (enabled.contains(entry.id)) active.add(entry);
        }
        if (active.isEmpty()) return null;

        File parent = root(context);
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create mod storage.");
        }
        File staging = new File(parent, "mod-" + UUID.randomUUID());
        if (!staging.mkdir()) throw new IOException("Could not create mod folder.");
        try {
            for (ModEntry entry : active) {
                File source = validatedDirectory(context, entry.id);
                if (source != null) copyTree(source, staging);
            }
        } catch (IOException e) {
            deleteSnapshot(parent, staging);
            throw e;
        }
        return staging.getName();
    }

    private static void copyTree(File source, File destination) throws IOException {
        File[] children = source.listFiles();
        if (children == null) return;
        for (File child : children) {
            File target = new File(destination, child.getName());
            if (child.isDirectory()) {
                if (!target.isDirectory() && !target.mkdirs()) {
                    throw new IOException("Could not create folder: " + child.getName());
                }
                copyTree(child, target);
            } else {
                try (InputStream in = new FileInputStream(child);
                     FileOutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[65536];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        out.write(buffer, 0, count);
                    }
                }
            }
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static File root(Context context) {
        return new File(context.getFilesDir(), "mods");
    }

    static synchronized void importTree(Context context, Uri tree) throws IOException {
        File parent = root(context);
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create mod storage.");
        }
        File staging = new File(parent, "mod-" + UUID.randomUUID());
        if (!staging.mkdir()) throw new IOException("Could not create mod folder.");
        boolean stored = false;
        try {
            String id = DocumentsContract.getTreeDocumentId(tree);
            Import operation = new Import(context, tree, staging);
            operation.copyDirectory(id, staging, 0);
            if (operation.files == 0) throw new IOException("The selected folder has no files.");
            if (!looksLikeMod(staging)) {
                throw new IOException("Choose the mod folder containing modconfig.txt, files, "
                        + "textures, animations, sequences or segs. Extract ZIP files first.");
            }
            String label = documentName(context, tree, id);

            // Add the new snapshot to the list, enabled, then rebuild the
            // merged directory including it. Nothing is committed until the
            // merge succeeds, so a failure leaves the previous selection
            // untouched.
            List<ModEntry> mods = listMods(context);
            mods.add(new ModEntry(staging.getName(), label, true));
            Set<String> enabled = new HashSet<>();
            for (ModEntry entry : mods) {
                if (entry.enabled) enabled.add(entry.id);
            }
            String merged = buildMerged(context, mods, enabled);
            SharedPreferences.Editor editor = preferences(context).edit()
                    .putString(IDS, joinIds(mods))
                    .putString(ENABLED, joinIdList(enabledIdsInOrder(mods, enabled)))
                    .putString(LABEL_PREFIX + staging.getName(), label)
                    .remove(ACTIVE)
                    .remove(LABEL);
            if (merged != null) {
                editor.putString(MERGED, merged);
            }
            if (!editor.commit()) {
                throw new IOException("Could not save the mod selection.");
            }
            stored = true;
        } finally {
            if (!stored) deleteSnapshot(parent, staging);
        }
        cleanup(context);
    }

    private static boolean looksLikeMod(File directory) {
        if (new File(directory, "modconfig.txt").isFile()) return true;
        for (String name : new String[] {"files", "textures", "animations", "sequences", "segs"}) {
            if (new File(directory, name).isDirectory()) return true;
        }
        return false;
    }

    private static String documentName(Context context, Uri tree, String id) throws IOException {
        Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        try (Cursor cursor = context.getContentResolver().query(document,
                new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        }
        return "Imported mod";
    }

    static synchronized void cleanup(Context context) {
        File parent = root(context);
        File[] snapshots = parent.listFiles();
        if (snapshots == null) return;
        Set<String> keep = new HashSet<>();
        for (ModEntry entry : listMods(context)) {
            keep.add(entry.id);
        }
        String merged = preferences(context).getString(MERGED, "");
        if (merged != null && !merged.isEmpty()) keep.add(merged);
        String legacy = preferences(context).getString(ACTIVE, "");
        if (legacy != null && !legacy.isEmpty()) keep.add(legacy);
        for (File snapshot : snapshots) {
            if (!keep.contains(snapshot.getName())
                    && snapshot.getName().startsWith("mod-")) {
                deleteSnapshot(parent, snapshot);
            }
        }
    }

    private static void deleteSnapshot(File parent, File file) {
        try {
            // Never follow a link or a path outside this app's private mod store.
            if (!file.getCanonicalPath().startsWith(parent.getCanonicalPath() + File.separator)) return;
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteSnapshot(parent, child);
            file.delete();
        } catch (IOException ignored) {
            // A failed cleanup must not invalidate the newly imported mod.
        }
    }

    private static final class Import {
        final Context context;
        final Uri tree;
        final File root;
        final Set<String> visited = new HashSet<>();
        long bytes;
        int entries;
        int files;

        Import(Context context, Uri tree, File root) {
            this.context = context;
            this.tree = tree;
            this.root = root;
        }

        void copyDirectory(String id, File destination, int depth) throws IOException {
            if (depth > MAX_DEPTH || !visited.add(id)) {
                throw new IOException("The mod folder is too deeply nested or contains a loop.");
            }
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
            String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE};
            try (Cursor cursor = context.getContentResolver().query(children, columns, null, null, null)) {
                if (cursor == null) throw new IOException("Could not read the selected folder.");
                while (cursor.moveToNext()) {
                    if (++entries > MAX_ENTRIES) throw new IOException("The mod contains too many files.");
                    String childId = cursor.getString(0);
                    String name = cursor.getString(1);
                    if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")
                            || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
                            || name.indexOf('\0') >= 0) {
                        throw new IOException("The mod contains an invalid file name.");
                    }
                    File target = new File(destination, name);
                    String path = target.getCanonicalPath();
                    if (!path.startsWith(root.getCanonicalPath() + File.separator)
                            || path.getBytes(java.nio.charset.StandardCharsets.UTF_8).length >= 1000) {
                        throw new IOException("The mod contains an invalid or overly long path.");
                    }
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))) {
                        if (!target.mkdir()) throw new IOException("Could not create folder: " + name);
                        copyDirectory(childId, target, depth + 1);
                    } else {
                        if (!target.createNewFile()) throw new IOException("Duplicate file name: " + name);
                        Uri source = DocumentsContract.buildDocumentUriUsingTree(tree, childId);
                        try (InputStream in = context.getContentResolver().openInputStream(source);
                             FileOutputStream out = new FileOutputStream(target)) {
                            if (in == null) throw new IOException("Could not read file: " + name);
                            byte[] buffer = new byte[65536];
                            int count;
                            while ((count = in.read(buffer)) != -1) {
                                bytes += count;
                                if (bytes > MAX_BYTES) throw new IOException("The mod exceeds the 2 GB import limit.");
                                out.write(buffer, 0, count);
                            }
                        }
                        files++;
                    }
                }
            }
        }
    }
}
