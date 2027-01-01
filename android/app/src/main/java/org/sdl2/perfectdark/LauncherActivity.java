package org.sdl2.perfectdark;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Launcher screen: play, ROM and mod management, and the Android-specific
 * settings. Settings are pd.ini keys, so the launcher and the game's own
 * options menu read and write the same file.
 */
public class LauncherActivity extends AppCompatActivity {
    private static final int PICK_MOD = 0x5045;
    private static final int PICK_ROM = 0x5046;

    private static final int COL_BG = 0xFF101418;
    private static final int COL_TEXT = 0xFFE8EDF2;
    private static final int COL_MUTED = 0xFF9AA5B1;
    private static final int COL_DIVIDER = 0xFF2A3038;
    private static final int COL_PRIMARY = 0xFF2EE06F;
    private static final int COL_ON_PRIMARY = 0xFF0B120E;
    private static final int COL_WARN = 0xFFFFC400;
    private static final int COL_ERROR = 0xFFFF6B60;
    private static final int COL_CARD = 0xFF1C2129;
    private static final int COL_STROKE = 0xFF39424E;

    private static final Object PD_INI_LOCK = new Object();

    private TextView romText;
    private MaterialButton play;
    private MaterialButton chooseRom;
    private TextView modSummary;
    private LinearLayout modList;
    private TextView modEmpty;
    private TextView modBusyText;
    private MaterialButton addMod;
    private TextView audioDriverValue;
    private TextView bufferSizeValue;
    private TextView framerateValue;
    private TextView orientationValue;
    private TextView layoutValue;
    private SwitchMaterial iconsSwitch;
    private SwitchMaterial hapticsSwitch;
    private SwitchMaterial zonesSwitch;
    private final List<Runnable> settingUpdaters = new ArrayList<>();
    private View playPanel;
    private View modsPanel;
    private View settingsPanel;
    private BottomNavigationView navView;
    private boolean busy;
    private String busyMessage = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COL_BG);

        FrameLayout pages = new FrameLayout(this);
        root.addView(pages, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        playPanel = buildPlayPanel();
        modsPanel = buildModsPanel();
        settingsPanel = buildSettingsPanel();
        pages.addView(playPanel);
        pages.addView(modsPanel);
        pages.addView(settingsPanel);

        navView = new BottomNavigationView(this);
        navView.inflateMenu(R.menu.bottom_nav);
        navView.setBackgroundColor(0xFF14181D);
        navView.setOnItemSelectedListener(item -> {
            showTab(item.getItemId());
            return true;
        });
        root.addView(navView);
        showTab(R.id.tab_play);

        setContentView(root);
        ModStorage.cleanup(this);
        refresh();
    }

    private void showTab(int id) {
        playPanel.setVisibility(id == R.id.tab_play ? View.VISIBLE : View.GONE);
        modsPanel.setVisibility(id == R.id.tab_mods ? View.VISIBLE : View.GONE);
        settingsPanel.setVisibility(id == R.id.tab_settings ? View.VISIBLE : View.GONE);
    }

    // -- panels --------------------------------------------------------

    private LinearLayout panelContent(ScrollView scroll) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        content.setPadding(pad, dp(20), pad, dp(28));
        scroll.addView(content);
        return content;
    }

    private ScrollView newScrollPanel() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COL_BG);
        return scroll;
    }

    private View buildPlayPanel() {
        ScrollView scroll = newScrollPanel();
        LinearLayout content = panelContent(scroll);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams logoParams =
                new LinearLayout.LayoutParams(dp(56), dp(56));
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(logo, logoParams);

        TextView title = text(content, "Perfect Dark", 24, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(10), 0, 0);

        TextView version = text(content, "v" + packageVersion(), 14, false);
        version.setTextColor(COL_MUTED);
        version.setGravity(Gravity.CENTER);

        // ROM card.
        MaterialCardView romCard = card(content);
        LinearLayout romBox = cardContent(romCard);
        romText = text(romBox, "", 16, true);
        chooseRom = secondaryButton(romBox, "Choose ROM", v -> pickRom());
        LinearLayout.LayoutParams chooseParams =
                (LinearLayout.LayoutParams) chooseRom.getLayoutParams();
        chooseParams.topMargin = dp(10);
        chooseRom.setLayoutParams(chooseParams);

        // Play.
        play = new MaterialButton(this);
        play.setText("Play");
        play.setTextSize(18);
        play.setCornerRadius(dp(12));
        play.setBackgroundTintList(android.content.res.ColorStateList.valueOf(COL_PRIMARY));
        play.setTextColor(COL_ON_PRIMARY);
        play.setTypeface(play.getTypeface(), android.graphics.Typeface.BOLD);
        play.setOnClickListener(v -> startGame());
        LinearLayout.LayoutParams playParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        playParams.topMargin = dp(18);
        content.addView(play, playParams);

        // Mod summary.
        MaterialCardView modCard = card(content);
        LinearLayout modBox = cardContent(modCard);
        modSummary = text(modBox, "", 16, true);
        MaterialButton manage = secondaryButton(modBox, "Manage mods", v -> {
            if (navView != null) navView.setSelectedItemId(R.id.tab_mods);
        });
        LinearLayout.LayoutParams manageParams =
                (LinearLayout.LayoutParams) manage.getLayoutParams();
        manageParams.topMargin = dp(10);
        manage.setLayoutParams(manageParams);

        return scroll;
    }

    private View buildModsPanel() {
        ScrollView scroll = newScrollPanel();
        LinearLayout content = panelContent(scroll);

        text(content, "Mods", 22, true);
        TextView intro = text(content,
                "Imported mods are copied into the app. Enabled mods are loaded "
                        + "together, in list order; later ones win where files clash.",
                14, false);
        intro.setTextColor(COL_MUTED);
        intro.setPadding(0, dp(6), 0, dp(14));

        addMod = secondaryButton(content, "Add mod folder", v -> {
            try {
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivityForResult(picker, PICK_MOD);
            } catch (Exception e) {
                showError("Could not open the folder picker.");
            }
        });

        modBusyText = text(content, "", 14, false);
        modBusyText.setTextColor(COL_WARN);
        modBusyText.setPadding(dp(4), dp(10), dp(4), 0);

        modList = new LinearLayout(this);
        modList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        listParams.topMargin = dp(8);
        content.addView(modList, listParams);

        modEmpty = text(content, "No mods imported yet.", 16, false);
        modEmpty.setTextColor(COL_MUTED);
        modEmpty.setPadding(dp(4), dp(16), dp(4), 0);

        TextView help = text(content,
                "Extract a PC-port mod, then choose the folder containing "
                        + "modconfig.txt or its files/textures folders. Mods requiring a "
                        + "different executable or a netplay build are not supported.",
                13, false);
        help.setTextColor(COL_MUTED);
        help.setPadding(dp(4), dp(16), dp(4), 0);

        return scroll;
    }

    private View buildSettingsPanel() {
        ScrollView scroll = newScrollPanel();
        LinearLayout content = panelContent(scroll);

        text(content, "Settings", 22, true);
        TextView note = text(content,
                "Audio driver, buffer size and orientation apply the next time the game starts.",
                13, false);
        note.setTextColor(COL_MUTED);
        note.setPadding(0, dp(6), 0, 0);

        section(content, "Audio");
        audioDriverValue = choiceRow(content, "Audio driver", v -> {
            String[] labels = {"OpenSL ES", "AAudio", "Android (AudioTrack)"};
            int[] values = {1, 2, 3};
            int current = indexOf(values, getPrefInt("Android.AudioDriver", 1));
            choose("Audio driver", labels, current, which -> {
                setPrefInt("Android.AudioDriver", values[which]);
                refreshSettings();
            });
        });
        divider(content);

        bufferSizeValue = choiceRow(content, "Audio buffer size", v -> {
            String[] labels = {"256 samples", "512 samples", "1024 samples", "2048 samples"};
            int[] values = {256, 512, 1024, 2048};
            int current = indexOf(values, getPrefInt("Audio.BufferSize", 512));
            choose("Audio buffer size", labels, current, which -> {
                setPrefInt("Audio.BufferSize", values[which]);
                refreshSettings();
            });
        });

        section(content, "Display");
        framerateValue = choiceRow(content, "Frame rate limit", v -> {
            String[] labels = {"Auto", "30 fps", "60 fps", "120 fps"};
            int[] values = {0, 30, 60, 120};
            int current = indexOf(values, getPrefInt("Video.FramerateLimit", 0));
            choose("Frame rate limit", labels, current, which -> {
                setPrefInt("Video.FramerateLimit", values[which]);
                refreshSettings();
            });
        });
        divider(content);

        orientationValue = choiceRow(content, "Orientation", v -> {
            String[] labels = {"Landscape", "Sensor", "Portrait"};
            int[] values = {0, 1, 2};
            int current = indexOf(values, getPrefInt("Android.Orientation", 0));
            choose("Orientation", labels, current, which -> {
                setPrefInt("Android.Orientation", values[which]);
                refreshSettings();
            });
        });

        divider(content);
        boolRow(content, "VSync", "Video.VSync", 1);
        divider(content);
        intChoiceRow(content, "MSAA", "Video.MSAA", 1,
                new String[]{"1x", "2x", "4x", "8x", "16x"},
                new int[]{1, 2, 4, 8, 16});
        divider(content);
        intChoiceRow(content, "Texture filter", "Video.TextureFilter", 1,
                new String[]{"None", "Linear", "Three-point"},
                new int[]{0, 1, 2});
        divider(content);
        floatChoiceRow(content, "Field of view", "Game.Player1.FovY", 60f,
                new String[]{"50", "60", "70", "80", "90", "100", "110"},
                new float[]{50f, 60f, 70f, 80f, 90f, 100f, 110f});

        section(content, "Touch");
        iconsSwitch = switchRow(content, "Button icons",
                getPrefInt("Touch.ButtonIcons", 1) != 0,
                on -> setPrefInt("Touch.ButtonIcons", on ? 1 : 0));
        divider(content);
        hapticsSwitch = switchRow(content, "Haptics",
                getPrefInt("Touch.Haptics", 1) != 0,
                on -> setPrefInt("Touch.Haptics", on ? 1 : 0));
        divider(content);
        zonesSwitch = switchRow(content, "Show touch zones",
                getPrefInt("Touch.ShowZones", 0) != 0,
                on -> setPrefInt("Touch.ShowZones", on ? 1 : 0));
        divider(content);

        layoutValue = choiceRow(content, "Layout", v -> {
            String[] labels = {"Gamepad", "Arc", "Minimal"};
            int[] values = {0, 1, 2};
            int current = indexOf(values, getPrefInt("Touch.Layout", 0));
            choose("Layout", labels, current, which -> {
                setPrefInt("Touch.Layout", values[which]);
                refreshSettings();
            });
        });

        divider(content);
        floatChoiceRow(content, "Overlay opacity", "Touch.Opacity", 0.75f,
                new String[]{"25%", "50%", "75%", "100%"},
                new float[]{0.25f, 0.5f, 0.75f, 1.0f});
        divider(content);
        floatChoiceRow(content, "Stick size", "Touch.StickSize", 1.0f,
                new String[]{"50%", "75%", "100%", "125%", "150%", "200%"},
                new float[]{0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f});
        divider(content);
        floatChoiceRow(content, "Stick deadzone", "Touch.Deadzone", 0.15f,
                new String[]{"0%", "10%", "15%", "20%", "30%"},
                new float[]{0f, 0.1f, 0.15f, 0.2f, 0.3f});
        divider(content);
        floatChoiceRow(content, "Button scale", "Touch.ButtonScale", 1.0f,
                new String[]{"60%", "80%", "100%", "120%", "140%", "160%"},
                new float[]{0.6f, 0.8f, 1.0f, 1.2f, 1.4f, 1.6f});
        divider(content);
        floatChoiceRow(content, "Look sensitivity X", "Touch.LookSensX", 1.0f,
                new String[]{"0.5", "1.0", "1.5", "2.0", "3.0"},
                new float[]{0.5f, 1.0f, 1.5f, 2.0f, 3.0f});
        divider(content);
        floatChoiceRow(content, "Look sensitivity Y", "Touch.LookSensY", 1.0f,
                new String[]{"0.5", "1.0", "1.5", "2.0", "3.0"},
                new float[]{0.5f, 1.0f, 1.5f, 2.0f, 3.0f});
        divider(content);
        floatChoiceRow(content, "Aim sensitivity", "Touch.AimSensitivity", 1.5f,
                new String[]{"0.5", "1.0", "1.5", "2.0", "3.0"},
                new float[]{0.5f, 1.0f, 1.5f, 2.0f, 3.0f});
        divider(content);
        floatChoiceRow(content, "Mouse speed X", "Input.MouseSpeedX", 2.5f,
                new String[]{"1.0", "1.5", "2.5", "4.0"},
                new float[]{1.0f, 1.5f, 2.5f, 4.0f});
        divider(content);
        floatChoiceRow(content, "Mouse speed Y", "Input.MouseSpeedY", 2.5f,
                new String[]{"1.0", "1.5", "2.5", "4.0"},
                new float[]{1.0f, 1.5f, 2.5f, 4.0f});
        divider(content);

        MaterialButton editLayout = secondaryButton(content, "Edit button positions",
                v -> startActivity(new Intent(this, LayoutEditorActivity.class)));
        LinearLayout.LayoutParams editParams =
                (LinearLayout.LayoutParams) editLayout.getLayoutParams();
        editParams.topMargin = dp(14);
        editLayout.setLayoutParams(editParams);

        TextView editNote = text(content,
                "Opens the layout editor. Drag the buttons to move them; positions apply in the game.",
                13, false);
        editNote.setTextColor(COL_MUTED);
        editNote.setPadding(dp(4), dp(10), dp(4), 0);

        section(content, "Game");
        boolRow(content, "Skip intro", "Game.SkipIntro", 0);
        divider(content);
        intChoiceRow(content, "Center HUD", "Game.CenterHUD", 0,
                new String[]{"None", "Normal (4:3)", "Wide (16:9)"},
                new int[]{0, 1, 2});
        divider(content);
        intChoiceRow(content, "Crosshair size", "Game.Player1.CrosshairSize", 2,
                new String[]{"0", "1", "2", "3", "4"},
                new int[]{0, 1, 2, 3, 4});
        divider(content);
        boolRow(content, "FOV affects zoom", "Game.Player1.FovAffectsZoom", 1);

        section(content, "Controller");
        boolRow(content, "Swap sticks", "Input.Player1.Binds.SwapSticks", 1);
        divider(content);
        boolRow(content, "Stick uses C buttons", "Input.Player1.Binds.StickCButtons", 0);
        divider(content);
        floatChoiceRow(content, "Rumble scale", "Input.Player1.Binds.RumbleScale", 0.5f,
                new String[]{"0%", "25%", "50%", "75%", "100%"},
                new float[]{0f, 0.25f, 0.5f, 0.75f, 1.0f});

        return scroll;
    }

    // -- view helpers --------------------------------------------------

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView text(LinearLayout parent, String value, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(COL_TEXT);
        view.setTextSize(size);
        if (bold) view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        parent.addView(view);
        return view;
    }

    private MaterialCardView card(LinearLayout parent) {
        MaterialCardView card = new MaterialCardView(this);
        card.setRadius(dp(16));
        card.setCardBackgroundColor(COL_CARD);
        card.setStrokeColor(COL_STROKE);
        card.setStrokeWidth(dp(1));
        card.setCardElevation(0);
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(16);
        parent.addView(card, params);
        return card;
    }

    private LinearLayout cardContent(MaterialCardView card) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.addView(box);
        return box;
    }

    private MaterialButton secondaryButton(LinearLayout parent, String label,
                                           View.OnClickListener listener) {
        MaterialButton button = new MaterialButton(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setCornerRadius(dp(12));
        button.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(0xFF262C34));
        button.setTextColor(COL_TEXT);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        parent.addView(button, params);
        return button;
    }

    private void section(LinearLayout parent, String label) {
        TextView header = new TextView(this);
        header.setText(label);
        header.setAllCaps(true);
        header.setTextColor(COL_MUTED);
        header.setTextSize(13);
        header.setPadding(dp(4), dp(22), dp(4), dp(6));
        parent.addView(header);
    }

    private void divider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(COL_DIVIDER);
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1);
        params.topMargin = dp(2);
        params.bottomMargin = dp(2);
        parent.addView(line, params);
    }

    private interface ChoiceListener {
        void onChoice(int which);
    }

    private void choose(String title, String[] labels, int current, ChoiceListener listener) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setSingleChoiceItems(labels, current, (dialog, which) -> {
                    dialog.dismiss();
                    listener.onChoice(which);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** A choice row backed by an integer pd.ini key. */
    private TextView intChoiceRow(LinearLayout parent, String label, String key, int def,
                                  String[] labels, int[] values) {
        TextView value = choiceRow(parent, label, v -> {
            int current = indexOf(values, getPrefInt(key, def));
            choose(label, labels, current, which -> {
                setPrefInt(key, values[which]);
                refreshSettings();
            });
        });
        settingUpdaters.add(() -> value.setText(labels[indexOf(values, getPrefInt(key, def))]));
        value.setText(labels[indexOf(values, getPrefInt(key, def))]);
        return value;
    }

    /** A choice row backed by a float pd.ini key. */
    private TextView floatChoiceRow(LinearLayout parent, String label, String key, float def,
                                    String[] labels, float[] values) {
        TextView value = choiceRow(parent, label, v -> {
            int current = nearestIndex(values, getPrefFloat(key, def));
            choose(label, labels, current, which -> {
                setPrefValue(key, String.format(Locale.US, "%.5f", values[which]));
                refreshSettings();
            });
        });
        settingUpdaters.add(() -> value.setText(labels[nearestIndex(values, getPrefFloat(key, def))]));
        value.setText(labels[nearestIndex(values, getPrefFloat(key, def))]);
        return value;
    }

    /** A switch row backed by a 0/1 pd.ini key. */
    private SwitchMaterial boolRow(LinearLayout parent, String label, String key, int def) {
        SwitchMaterial toggle = switchRow(parent, label, getPrefInt(key, def) != 0,
                on -> setPrefInt(key, on ? 1 : 0));
        settingUpdaters.add(() -> toggle.setChecked(getPrefInt(key, def) != 0));
        return toggle;
    }

    private static int nearestIndex(float[] values, float current) {
        int best = 0;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < values.length; ++i) {
            float dist = Math.abs(values[i] - current);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    private TextView choiceRow(LinearLayout parent, String label, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(12), dp(4), dp(12));
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setClickable(true);
        row.setOnClickListener(listener);

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextColor(COL_TEXT);
        name.setTextSize(16);
        row.addView(name, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView value = new TextView(this);
        value.setTextColor(COL_MUTED);
        value.setTextSize(16);
        row.addView(value);

        TextView chevron = new TextView(this);
        chevron.setText("›");
        chevron.setTextColor(COL_MUTED);
        chevron.setTextSize(20);
        chevron.setPadding(dp(8), 0, 0, 0);
        row.addView(chevron);

        parent.addView(row);
        return value;
    }

    private interface SwitchListener {
        void onSwitch(boolean on);
    }

    private SwitchMaterial switchRow(LinearLayout parent, String label, boolean checked,
                                     SwitchListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(8), dp(4), dp(8));

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextColor(COL_TEXT);
        name.setTextSize(16);
        row.addView(name, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        SwitchMaterial toggle = new SwitchMaterial(this);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener((btn, on) -> listener.onSwitch(on));
        row.addView(toggle);

        parent.addView(row);
        return toggle;
    }

    // -- actions -------------------------------------------------------

    private void startGame() {
        Intent game = new Intent(this, SDLActivity.class);
        File active = ModStorage.activeDirectory(this);
        if (active != null) game.putExtra("mod_directory", active.getName());
        play.setEnabled(false);
        startActivity(game);
    }

    private interface BoolTask {
        boolean run() throws Exception;
    }

    private void runBusy(String message, BoolTask task, String errorTitle) {
        if (busy) return;
        busy = true;
        busyMessage = message;
        refresh();
        new Thread(() -> {
            boolean ok = false;
            String error = null;
            try {
                ok = task.run();
            } catch (Exception e) {
                error = e.getMessage();
            }
            final boolean success = ok;
            final String failure = error;
            runOnUiThread(() -> {
                busy = false;
                busyMessage = "";
                if (isFinishing() || isDestroyed()) return;
                refresh();
                if (!success) {
                    new MaterialAlertDialogBuilder(LauncherActivity.this)
                            .setTitle(errorTitle)
                            .setMessage(failure != null ? failure
                                    : "Something went wrong. Try again.")
                            .setPositiveButton("OK", null)
                            .show();
                }
            });
        }, "LauncherWork").start();
    }

    private void refreshMods() {
        modList.removeAllViews();
        List<ModStorage.ModEntry> mods = ModStorage.listMods(this);
        modEmpty.setVisibility(mods.isEmpty() ? View.VISIBLE : View.GONE);
        modBusyText.setText(busyMessage);
        modBusyText.setVisibility(busyMessage.isEmpty() ? View.GONE : View.VISIBLE);

        for (ModStorage.ModEntry entry : mods) {
            MaterialCardView card = new MaterialCardView(this);
            card.setRadius(dp(16));
            card.setCardBackgroundColor(COL_CARD);
            card.setStrokeColor(COL_STROKE);
            card.setStrokeWidth(dp(1));
            card.setCardElevation(0);
            LinearLayout.LayoutParams cardParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.topMargin = dp(10);
            modList.addView(card, cardParams);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(10), dp(12), dp(10));
            card.addView(row);

            TextView label = new TextView(this);
            label.setText(entry.label);
            label.setTextColor(COL_TEXT);
            label.setTextSize(16);
            row.addView(label, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            SwitchMaterial toggle = new SwitchMaterial(this);
            toggle.setChecked(entry.enabled);
            toggle.setEnabled(!busy);
            toggle.setOnCheckedChangeListener((btn, on) -> {
                toggle.setEnabled(false);
                runBusy("Applying mod changes…",
                        () -> ModStorage.setEnabled(getApplicationContext(), entry.id, on),
                        "Could not change the mod selection.");
            });
            row.addView(toggle);

            MaterialButton remove = new MaterialButton(this);
            remove.setText("Remove");
            remove.setAllCaps(false);
            remove.setCornerRadius(dp(10));
            remove.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(0xFF262C34));
            remove.setTextColor(COL_ERROR);
            remove.setEnabled(!busy);
            LinearLayout.LayoutParams removeParams =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
            removeParams.leftMargin = dp(8);
            remove.setLayoutParams(removeParams);
            remove.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                    .setTitle("Remove mod?")
                    .setMessage(entry.label + "\n\nThe imported copy in the app will be deleted.")
                    .setPositiveButton("Remove", (dialog, which) ->
                            runBusy("Removing mod…",
                                    () -> ModStorage.removeMod(getApplicationContext(), entry.id),
                                    "Could not remove the mod."))
                    .setNegativeButton("Cancel", null)
                    .show());
            row.addView(remove);
        }
    }

    private String packageVersion() {
        try {
            return getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void refresh() {
        play.setEnabled(!busy);
        addMod.setEnabled(!busy);
        chooseRom.setEnabled(!busy);

        File rom = new File(getFilesDir(), "pd.ntsc-final.z64");
        boolean hasRom = rom.exists() && rom.length() > 0;
        romText.setText(hasRom
                ? "ROM found: pd.ntsc-final.z64"
                : "ROM not found. Choose your NTSC v1.1 ROM to play.");
        romText.setTextColor(hasRom ? COL_TEXT : COL_WARN);
        chooseRom.setText(hasRom ? "Change ROM" : "Choose ROM");

        List<ModStorage.ModEntry> mods = ModStorage.listMods(this);
        int enabled = 0;
        for (ModStorage.ModEntry entry : mods) {
            if (entry.enabled) enabled++;
        }
        modSummary.setText(enabled == 0
                ? "No mod selected — original game"
                : enabled == 1 ? "Mod: " + ModStorage.activeLabel(this)
                : enabled + " mods enabled");

        refreshMods();
        refreshSettings();
    }

    private void refreshSettings() {
        int driver = getPrefInt("Android.AudioDriver", 1);
        audioDriverValue.setText(driver == 2 ? "AAudio"
                : driver == 3 ? "Android (AudioTrack)" : "OpenSL ES");
        bufferSizeValue.setText(getPrefInt("Audio.BufferSize", 512) + " samples");
        int fps = getPrefInt("Video.FramerateLimit", 0);
        framerateValue.setText(fps == 0 ? "Auto" : fps + " fps");
        int orientation = getPrefInt("Android.Orientation", 0);
        orientationValue.setText(orientation == 1 ? "Sensor"
                : orientation == 2 ? "Portrait" : "Landscape");
        int layout = getPrefInt("Touch.Layout", 0);
        layoutValue.setText(layout == 1 ? "Arc" : layout == 2 ? "Minimal" : "Gamepad");
        iconsSwitch.setChecked(getPrefInt("Touch.ButtonIcons", 1) != 0);
        hapticsSwitch.setChecked(getPrefInt("Touch.Haptics", 1) != 0);
        zonesSwitch.setChecked(getPrefInt("Touch.ShowZones", 0) != 0);
        for (Runnable updater : settingUpdaters) updater.run();
    }

    private static int indexOf(int[] values, int current) {
        for (int i = 0; i < values.length; ++i) {
            if (values[i] == current) return i;
        }
        return 0;
    }

    // -- ROM picking ---------------------------------------------------

    private void pickRom() {
        try {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            picker.addCategory(Intent.CATEGORY_OPENABLE);
            picker.setType("*/*");
            startActivityForResult(picker, PICK_ROM);
        } catch (Exception e) {
            showError("Could not open the file picker.");
        }
    }

    private void copyRom(Uri uri) throws Exception {
        File tmp = new File(getFilesDir(), "pd.ntsc-final.z64.tmp");
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("Could not open the chosen file.");
        try {
            OutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                out.flush();
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
        if (tmp.length() == 0) {
            tmp.delete();
            throw new Exception("The chosen file is empty.");
        }
        File dest = new File(getFilesDir(), "pd.ntsc-final.z64");
        if (!tmp.renameTo(dest)) {
            throw new Exception("Could not save the ROM.");
        }
    }

    // -- pd.ini --------------------------------------------------------

    private File pdIni() {
        return new File(getFilesDir(), "pd.ini");
    }

    // pd.ini is sectioned ([Touch] then bare keys), the way the game's
    // configSave writes it. Reads accept that form and the older full
    // dotted form; writes always use the sectioned form, otherwise the
    // game reads the key back under the wrong section and ignores it.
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

    private void setPrefInt(String key, int value) {
        setPrefValue(key, Integer.toString(value));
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
                // Rewrite from scratch below.
                raw.clear();
            }
            // Rebuild in sectioned form. An existing bare key under its
            // section is replaced in place; an old dotted line is dropped
            // and re-inserted under the right section below.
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
                    // Old dotted form: drop it, it is re-added under [section].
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
            } catch (Exception e) {
                showError("Could not save the setting.");
            }
        }
    }

    // -- activity result -----------------------------------------------

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == PICK_ROM) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null
                    || busy) {
                return;
            }
            final Uri uri = data.getData();
            runBusy("Copying ROM…", () -> {
                copyRom(uri);
                return true;
            }, "ROM not saved");
            return;
        }

        if (requestCode != PICK_MOD || resultCode != RESULT_OK || data == null
                || data.getData() == null || busy) return;
        final Uri tree = data.getData();
        runBusy("Importing mod… Keep the app open.", () -> {
            ModStorage.importTree(getApplicationContext(), tree);
            return true;
        }, "Mod not imported");
    }

    private void showError(String message) {
        new MaterialAlertDialogBuilder(this).setTitle("Error")
                .setMessage(message).setPositiveButton("OK", null).show();
    }

    @Override
    public void onBackPressed() {
        if (!busy) super.onBackPressed();
    }
}
