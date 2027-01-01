package org.sdl2.perfectdark;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draggable preview of the gameplay and menu buttons, in landscape like
 * the game. The MENU button switches between the two sets.
 *
 * Positions start from the same layout table the overlay uses
 * (port/src/touch.c) plus the saved Touch.BtnN offsets, and dragging writes
 * those offsets back to pd.ini, so the game applies them on its next start.
 * This is the one place buttons are moved from; the game itself has no
 * editor entry any more.
 */
public class LayoutEditorActivity extends AppCompatActivity {
    private static final int COL_BG = 0xFF101418;
    private static final int COL_PRIMARY = 0xFF2EE06F;
    private static final int COL_ON_PRIMARY = 0xFF0B120E;
    private static final int COL_SURFACE = 0xFF262C34;
    private static final int COL_TEXT = 0xFFE8EDF2;

    private static final Object PD_INI_LOCK = new Object();

    // idx, ox, oy, radius, anchor (0=BR, 1=TR, 2=TL, 3=BL), drawable
    private static final Object[][] DEFS = {
            {0, -1.25f, -1.25f, 0.85f, 1, R.drawable.btn_pause},
            {1, -3.10f, -5.10f, 0.95f, 0, R.drawable.btn_aim},
            {2, -5.10f, -3.10f, 0.95f, 0, R.drawable.btn_switch},
            {3, -3.10f, -3.10f, 0.95f, 0, R.drawable.btn_action},
            {4, -1.75f, -1.75f, 1.25f, 0, R.drawable.btn_fire},
            {5, -1.45f, -1.25f, 0.85f, 2, R.drawable.btn_alt},
            {12, -5.35f, -5.35f, 0.95f, 0, R.drawable.btn_reload},
    };
    // Menu buttons (idx 6..11 in touch.c): shown while a menu is open instead
    // of the gamepad. Same table format as DEFS.
    private static final Object[][] MENU_DEFS = {
            {6, -2.60f, -4.30f, 0.80f, 3, R.drawable.btn_up},
            {7, -2.60f, -0.90f, 0.80f, 3, R.drawable.btn_down},
            {8, -0.90f, -2.60f, 0.80f, 3, R.drawable.btn_left},
            {9, -4.30f, -2.60f, 0.80f, 3, R.drawable.btn_right},
            {10, -1.45f, -1.45f, 1.00f, 0, R.drawable.btn_ok},
            {11, -4.05f, -1.45f, 0.90f, 0, R.drawable.btn_back},
    };
    // Per-preset overrides for R, B, A, Z (idx 1..4): ox, oy, radius.
    private static final float[][] ARC = {
            {}, {-3.15f, -4.55f, 0.85f}, {-5.05f, -2.55f, 0.85f},
            {-3.15f, -2.55f, 0.85f}, {-1.45f, -1.45f, 1.25f}};
    private static final float[][] MINIMAL = {
            {}, {-3.25f, -4.45f, 0.90f}, {-5.25f, -2.35f, 0.90f},
            {-3.25f, -2.35f, 0.90f}, {-1.55f, -1.55f, 1.35f}};

    private FrameLayout preview;
    private final List<Holder> holders = new ArrayList<>();
    private final Map<Integer, float[]> offsets = new HashMap<>();
    private int preset;

    private static final class Holder {
        Object[] def;
        ImageView view;
        float defaultX;
        float defaultY;
        float size;
        boolean menuGroup;
    }

    private boolean showingMenu;

    private static java.util.List<Object[]> allDefs() {
        java.util.List<Object[]> all = new ArrayList<>();
        for (Object[] def : DEFS) all.add(def);
        for (Object[] def : MENU_DEFS) all.add(def);
        return all;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(COL_BG);
        getWindow().setNavigationBarColor(COL_BG);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(COL_BG);

        preview = new FrameLayout(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_HORIZONTAL);
        topBar.setPadding(0, dp(14), 0, 0);

        MaterialButton done = new MaterialButton(this);
        done.setText("DONE");
        done.setCornerRadius(dp(12));
        done.setBackgroundTintList(ColorStateList.valueOf(COL_PRIMARY));
        done.setTextColor(COL_ON_PRIMARY);
        done.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams doneParams =
                new LinearLayout.LayoutParams(dp(140), dp(48));
        topBar.addView(done, doneParams);

        MaterialButton reset = new MaterialButton(this);
        reset.setText("RESET");
        reset.setCornerRadius(dp(12));
        reset.setBackgroundTintList(ColorStateList.valueOf(COL_SURFACE));
        reset.setTextColor(COL_TEXT);
        LinearLayout.LayoutParams resetParams =
                new LinearLayout.LayoutParams(dp(140), dp(48));
        resetParams.leftMargin = dp(12);
        reset.setLayoutParams(resetParams);
        reset.setOnClickListener(v -> {
            for (Object[] def : allDefs()) {
                int idx = (Integer) def[0];
                setPrefValue("Touch.Btn" + idx + ".X", "0.00000");
                setPrefValue("Touch.Btn" + idx + ".Y", "0.00000");
            }
            reloadOffsets();
            layoutAll();
        });
        topBar.addView(reset);

        MaterialButton toggle = new MaterialButton(this);
        toggle.setText("MENU");
        toggle.setCornerRadius(dp(12));
        toggle.setBackgroundTintList(ColorStateList.valueOf(COL_SURFACE));
        toggle.setTextColor(COL_TEXT);
        LinearLayout.LayoutParams toggleParams =
                new LinearLayout.LayoutParams(dp(140), dp(48));
        toggleParams.leftMargin = dp(12);
        toggle.setLayoutParams(toggleParams);
        toggle.setOnClickListener(v -> {
            showingMenu = !showingMenu;
            toggle.setText(showingMenu ? "GAME" : "MENU");
            applyGroupVisibility();
        });
        topBar.addView(toggle);

        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        root.addView(topBar, topParams);

        setContentView(root);
        reloadOffsets();
        buildButtons();
        preview.post(this::layoutAll);
        preview.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol || b - t != ob - ot) layoutAll();
        });
    }

    private void buildButtons() {
        for (Object[] def : allDefs()) {
            Holder holder = new Holder();
            holder.def = def;
            holder.menuGroup = (Integer) def[0] >= 6 && (Integer) def[0] <= 11;
            holder.view = new ImageView(this);
            holder.view.setImageResource((Integer) def[5]);
            holder.view.setScaleType(ImageView.ScaleType.FIT_XY);
            preview.addView(holder.view, new FrameLayout.LayoutParams(1, 1));
            attachDrag(holder);
            holders.add(holder);
        }
        applyGroupVisibility();
    }

    private void applyGroupVisibility() {
        for (Holder holder : holders) {
            holder.view.setVisibility(holder.menuGroup == showingMenu
                    ? View.VISIBLE : View.GONE);
        }
    }

    private void attachDrag(Holder holder) {
        holder.view.setOnTouchListener((view, event) -> {
            float tx = event.getX(), ty = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.bringToFront();
                    view.setTag(new float[]{event.getRawX(), event.getRawY(),
                            holder.view.getX(), holder.view.getY()});
                    view.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float[] start = (float[]) view.getTag();
                    if (start == null) return false;
                    // The preview fills the screen, so its coordinates are
                    // the raw ones minus the preview's own offset (0 here).
                    float nx = start[2] + (event.getRawX() - start[0]);
                    float ny = start[3] + (event.getRawY() - start[1]);
                    place(holder, nx, ny);
                    saveOffset(holder, nx, ny);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    persistOffset(holder);
                    view.setTag(null);
                    return true;
                default:
                    return false;
            }
        });
    }

    private void place(Holder holder, float left, float top) {
        FrameLayout.LayoutParams params =
                (FrameLayout.LayoutParams) holder.view.getLayoutParams();
        params.width = Math.round(holder.size);
        params.height = Math.round(holder.size);
        params.leftMargin = Math.round(left);
        params.topMargin = Math.round(top);
        holder.view.setLayoutParams(params);
    }

    private void saveOffset(Holder holder, float left, float top) {
        int idx = (Integer) holder.def[0];
        float cx = left + holder.size / 2f;
        float cy = top + holder.size / 2f;
        float offX = clamp((cx - holder.defaultX) / preview.getWidth(), -1f, 1f);
        float offY = clamp((cy - holder.defaultY) / preview.getHeight(), -1f, 1f);
        offsets.put(idx, new float[]{offX, offY});
    }

    private void persistOffset(Holder holder) {
        int idx = (Integer) holder.def[0];
        float[] off = offsets.get(idx);
        if (off == null) return;
        setPrefValue("Touch.Btn" + idx + ".X", String.format(Locale.US, "%.5f", off[0]));
        setPrefValue("Touch.Btn" + idx + ".Y", String.format(Locale.US, "%.5f", off[1]));
    }

    private void layoutAll() {
        int w = preview.getWidth(), h = preview.getHeight();
        if (w == 0 || h == 0) return;
        float unit = Math.min(w, h) * 0.085f;
        for (Holder holder : holders) {
            float[] layout = layoutOf(holder.def);
            float ox = layout[0], oy = layout[1], rad = layout[2];
            int anchor = (Integer) holder.def[4];
            float defaultX, defaultY;
            switch (anchor) {
                case 1: defaultX = w + ox * unit; defaultY = -oy * unit; break;
                case 2: defaultX = -ox * unit; defaultY = -oy * unit; break;
                case 3: defaultX = -ox * unit; defaultY = h + oy * unit; break;
                default: defaultX = w + ox * unit; defaultY = h + oy * unit; break;
            }
            holder.defaultX = defaultX;
            holder.defaultY = defaultY;

            int idx = (Integer) holder.def[0];
            if (idx == 5) {
                // The L artwork is a wide pill: size the square image by height.
                holder.size = (rad * unit * 1.24f) / 0.577f;
            } else {
                holder.size = (rad * unit * 2f * 0.92f) / 0.896f;
            }

            float[] off = offsets.get(idx);
            float cx = defaultX + (off != null ? off[0] * w : 0f);
            float cy = defaultY + (off != null ? off[1] * h : 0f);
            place(holder, cx - holder.size / 2f, cy - holder.size / 2f);
        }
    }

    private float[] layoutOf(Object[] def) {
        int idx = (Integer) def[0];
        float ox = (Float) def[1];
        float oy = (Float) def[2];
        float rad = (Float) def[3];
        float[][] table = preset == 1 ? ARC : preset == 2 ? MINIMAL : null;
        if (table != null && idx >= 1 && idx <= 4 && table[idx].length == 3) {
            ox = table[idx][0];
            oy = table[idx][1];
            rad = table[idx][2];
        }
        return new float[]{ox, oy, rad};
    }

    private void reloadOffsets() {
        preset = getPrefInt("Touch.Layout", 0);
        offsets.clear();
        for (Object[] def : allDefs()) {
            int idx = (Integer) def[0];
            offsets.put(idx, new float[]{
                    getPrefFloat("Touch.Btn" + idx + ".X", 0f),
                    getPrefFloat("Touch.Btn" + idx + ".Y", 0f)});
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    // -- pd.ini (same helpers as the launcher) --------------------------

    private File pdIni() {
        return new File(getFilesDir(), "pd.ini");
    }

    // Sectioned form ([Touch] then bare keys), as configSave writes it.
    // Reads also accept the older full dotted form; writes use sections.
    private static String sectionOf(String key) {
        int dot = key.lastIndexOf('.');
        return dot >= 0 ? key.substring(0, dot) : "";
    }

    private static String bareOf(String key) {
        int dot = key.lastIndexOf('.');
        return dot >= 0 ? key.substring(dot + 1) : key;
    }

    private String readPrefValueLocked(String key) {
        File file = pdIni();
        if (!file.exists()) return null;
        String section = sectionOf(key);
        String bare = bareOf(key);
        String curSec = "";
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(file));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("[") && line.endsWith("]")) {
                    curSec = line.substring(1, line.length() - 1).trim();
                } else if (line.startsWith(key + "=")) {
                    return line.substring(line.indexOf('=') + 1).trim();
                } else if (curSec.equals(section) && line.startsWith(bare + "=")) {
                    return line.substring(line.indexOf('=') + 1).trim();
                }
            }
        } catch (Exception ignored) {
            // Missing or unreadable file: no value.
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Exception ignored) { }
            }
        }
        return null;
    }

    private int getPrefInt(String key, int def) {
        synchronized (PD_INI_LOCK) {
            try {
                String value = readPrefValueLocked(key);
                if (value != null) return Integer.parseInt(value);
            } catch (Exception ignored) {
                // Use the default.
            }
            return def;
        }
    }

    private float getPrefFloat(String key, float def) {
        synchronized (PD_INI_LOCK) {
            try {
                String value = readPrefValueLocked(key);
                if (value != null) return Float.parseFloat(value);
            } catch (Exception ignored) {
                // Use the default.
            }
            return def;
        }
    }

    private void setPrefValue(String key, String value) {
        synchronized (PD_INI_LOCK) {
            File file = pdIni();
            String section = sectionOf(key);
            String bare = bareOf(key);
            List<String> lines = new ArrayList<>();
            List<String> raw = new ArrayList<>();
            try {
                if (file.exists()) {
                    BufferedReader reader =
                            new BufferedReader(new FileReader(file));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        raw.add(line);
                    }
                    reader.close();
                }
            } catch (Exception ignored) {
                raw.clear();
            }
            boolean found = false;
            int sectionHeader = -1;
            String curSec = "";
            for (String line : raw) {
                String trimmed = line.trim();
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    curSec = trimmed.substring(1, trimmed.length() - 1).trim();
                    if (curSec.equals(section)) sectionHeader = lines.size();
                    lines.add(line);
                } else if (trimmed.startsWith(key + "=")) {
                    // Old dotted form: drop it, re-added under [section].
                } else if (curSec.equals(section) && trimmed.startsWith(bare + "=")) {
                    if (!found) {
                        lines.add(bare + "=" + value);
                        found = true;
                    }
                } else {
                    lines.add(line);
                }
            }
            if (!found) {
                if (sectionHeader >= 0) {
                    lines.add(sectionHeader + 1, bare + "=" + value);
                } else {
                    if (!lines.isEmpty()) lines.add("");
                    lines.add("[" + section + "]");
                    lines.add(bare + "=" + value);
                }
            }

            File tmp = new File(getFilesDir(), "pd.ini.tmp");
            try {
                BufferedWriter writer = new BufferedWriter(new FileWriter(tmp));
                for (String line : lines) {
                    writer.write(line);
                    writer.newLine();
                }
                writer.close();
                if (!tmp.renameTo(file)) {
                    tmp.delete();
                }
            } catch (Exception ignored) {
                // The position stays where it was dragged on screen; the
                // next successful save writes it again.
            }
        }
    }
}
