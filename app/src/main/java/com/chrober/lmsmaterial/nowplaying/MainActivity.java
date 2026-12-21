package com.chrober.lmsmaterial.nowplaying;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import org.json.JSONArray;
import org.json.JSONObject;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Native, view-only wrapper for Material Skin's /material/np-only endpoint. */
public final class MainActivity extends Activity {
    private static final String PREFS_NAME = "material_now_playing";
    private static final String KEY_SERVER = "server";
    private static final String KEY_PLAYER = "player_id";
    private static final String KEY_KEEP_AWAKE = "keep_awake";
    private static final String DISPLAY_LOG_TAG = "LyrionDisplayMode";
    private static final String KEY_SHOW_PROGRESS = "show_progress";
    private static final String KEY_SHOW_TECH_INFO = "show_technical_info";
    private static final String KEY_SHOW_QUEUE_POSITION = "show_queue_position";
    private static final String KEY_SHOW_CLOCK = "show_material_clock";
    private static final String KEY_SHOW_PLAYER_NAME = "show_player_name";
    private static final String KEY_SHOW_TRACK_NUMBER = "show_track_number";
    private static final String KEY_SHOW_BACKGROUND_IMAGE = "show_background_image";
    private static final String KEY_DISPLAY_FONT = "display_font";
    private static final String KEY_COVER_TRANSITION = "cover_transition";
    private static final String KEY_BACKGROUND_TRANSITION = "background_transition";
    private static final String KEY_TRACK_TEXT_TRANSITION = "track_text_transition";
    private static final String KEY_TRANSITION_DURATION = "transition_duration_ms";
    private static final String KEY_ANIMATE_TRACK_CHANGES = "animate_track_changes";
    private static final String KEY_SHOW_ARTIST_CONTEXT = "show_artist_context";
    private static final String KEY_THEME = "material_theme";
    private static final String KEY_COLOR = "material_color";
    private static final String KEY_COLOR_USAGE = "material_color_usage";
    private static final String KEY_SAMPLED_PROFILE = "material_sampled_profile";
    private static final String KEY_SAMPLED_BG = "material_sampled_background";
    private static final String KEY_SAMPLED_TEXT = "material_sampled_text";
    private static final String KEY_SAMPLED_ACCENT = "material_sampled_accent";

    private static final String STARTUP_LOG_TAG = "LyrionStartup";
    private static final String STARTUP_DETAIL_LOG_TAG = "LyrionStartupDetail";
    private static final long VISUAL_READY_TIMEOUT_MS = 1500L;
    private static final long GEAR_VISIBLE_MS = 5000L;
    private static final long GEAR_FADE_IN_MS = 230L;
    private static final long GEAR_FADE_OUT_MS = 700L;
    // Settings colors are resolved from the active Android system theme.
    private int BG;
    private int TEXT;
    private int SUBTEXT;
    private int ACCENT;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<LyrionPlayers.Player> playerOptions = new ArrayList<>();
    private final Runnable hideGear = this::fadeGearOut;
    private SharedPreferences prefs;
    private boolean displayVisible;
    private boolean resumed;
    private boolean supportsAwake;
    private DisplayManager displayManager;
    private boolean displayListenerRegistered;
    private final Runnable displayDiagnostics = this::logDisplayDiagnostics;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { }
        @Override public void onDisplayRemoved(int id) { }
        @Override public void onDisplayChanged(int id) {
            if (resumed && DisplayDiagnostics.display(MainActivity.this).getDisplayId() == id)
                scheduleDisplayDiagnostics(500);
        }
    };
    private int requestSerial;
    private String activeUrl;
    private WebView browser;
    private FrameLayout displayRoot;
    private TextView displayLoading;
    private String browserServer;
    private String appliedOptionsScript;
    private boolean browserReady;
    private StartupTimings startupTimings;
    private WebViewNavigationTrace navigationTrace;
    private long visualReadyGeneration;
    private boolean visualReadyPending;
    private boolean optionsEvaluationPending;
    private long optionsEvaluationSerial;
    private LinearLayout displayControls;
    private ImageButton gearButton;
    private Button playerSwitchButton;
    private AlertDialog playerPicker;
    private List<LyrionPlayers.Player> displayPlayers = Collections.emptyList();
    private String displayPlayersServer;
    private int playerLookupSerial = -1;
    private boolean playerLookupPending;
    private String playerLookupError;
    private EditText serverInput;
    private Spinner playerSpinner;
    private TextView playerStatus;
    private CheckBox awakeCheckbox;
    private CheckBox progressCheckbox;
    private CheckBox technicalCheckbox;
    private CheckBox queuePositionCheckbox;
    private CheckBox clockCheckbox;
    private CheckBox playerNameCheckbox;
    private Button returnButton;
    private ScrollView settingsScroll;
    private Spinner themeSpinner;
    private Spinner colorUsageSpinner;
    private Spinner colorSpinner;
    private final List<MaterialTheme.Option> themeOptions = MaterialTheme.builtInThemes();
    private final List<MaterialTheme.ColorOption> colorOptions = MaterialTheme.builtInColors();
    private String themeCatalogServer = "";
    private String themeCatalogPending = "";
    private String playersLoadedServer = "";
    private String draftServer;
    private String draftPlayerId;
    private int draftScrollY;
    // In-memory navigation state only; a new Activity session starts at the top.
    private int settingsSessionScrollY;
    private String settingsSessionFocus;
    private boolean settingsSessionPositionSaved;
    private int focusAfterAppearanceChange = -1;
    private OnlineFontBrowser.SessionOptions fontBrowserSession = new OnlineFontBrowser.SessionOptions();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof OnlineFontBrowser.SessionOptions)
            fontBrowserSession = (OnlineFontBrowser.SessionOptions) retained;
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        // A legacy background-only "none" selection now means native
        // rendering for the entire Now Playing UI. Preserve other choices.
        if ("none".equals(prefs.getString(KEY_BACKGROUND_TRANSITION, "sync"))) {
            SharedPreferences.Editor migration = prefs.edit().putString(KEY_BACKGROUND_TRANSITION, "sync");
            if (!prefs.contains(KEY_ANIMATE_TRACK_CHANGES))
                migration.putBoolean(KEY_ANIMATE_TRACK_CHANGES, false);
            migration.apply();
        }
        // Remove obsolete experimental preferences during in-place upgrades.
        if (prefs.contains("experimental_offscreen_preraster")
                || prefs.contains("experimental_early_now_playing")
                || prefs.contains("display_resolution")) {
            prefs.edit().remove("experimental_offscreen_preraster")
                    .remove("experimental_early_now_playing")
                    .remove("display_resolution").apply();
        }
        resolveThemePalette();
        displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        supportsAwake = getWindow() != null && displayManager != null
                && displayManager.getDisplays().length != 0;
        if (!acceptUrlOverride(getIntent())) {
            if (configured()) showDisplay(); else showSettings(null);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        acceptUrlOverride(intent);
    }

    /** Optional ADB convenience; no external URL is ever opened in a different app. */
    private boolean acceptUrlOverride(Intent intent) {
        // MainActivity is exported. An arbitrary third-party application must
        // not be able to overwrite the trusted server/player in production.
        if ((getApplicationInfo().flags
                & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return false;
        String raw = intent == null ? null : intent.getStringExtra("url");
        if (TextUtils.isEmpty(raw)) return false;
        try {
            Uri uri = Uri.parse(raw);
            String server = ServerAddress.normalize(uri.getScheme() + "://"
                    + uri.getEncodedAuthority());
            String player = uri.getQueryParameter("player");
            if (server == null || TextUtils.isEmpty(player)) return false;
            prefs.edit().putString(KEY_SERVER, server).putString(KEY_PLAYER, player).apply();
            showDisplay();
            return true;
        } catch (RuntimeException ignored) { return false; }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updateWakeFlag();
        if (displayManager != null && !displayListenerRegistered) {
            displayManager.registerDisplayListener(displayListener, handler);
            displayListenerRegistered = true;
        }
        if (displayVisible) scheduleDisplayDiagnostics(2500);
    }

    @Override protected void onPause() {
        resumed = false;
        if (displayListenerRegistered) {
            displayManager.unregisterDisplayListener(displayListener);
            displayListenerRegistered = false;
        }
        handler.removeCallbacks(displayDiagnostics);
        updateWakeFlag();
        super.onPause();
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return fontBrowserSession;
    }

    @Override protected void onDestroy() {
        // Invalidate callbacks from discovery, JSON-RPC and the Material probe.
        // A late callback must never show a dialog on a destroyed Activity.
        requestSerial++;
        displayVisible = false;
        themeCatalogPending = "";
        startupTimings = null;
        navigationTrace = null;
        optionsEvaluationPending = false;
        optionsEvaluationSerial++;
        invalidateVisualReady();
        handler.removeCallbacksAndMessages(null);
        destroyBrowser();
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && displayVisible) setFullscreen(true);
    }

    private boolean configured() {
        return ServerAddress.normalize(prefs.getString(KEY_SERVER, "")) != null
                && !TextUtils.isEmpty(prefs.getString(KEY_PLAYER, ""));
    }

    private void updateWakeFlag() {
        if (resumed && displayVisible && supportsAwake
                && prefs.getBoolean(KEY_KEEP_AWAKE, true)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void setFullscreen(boolean enabled) {
        getWindow().getDecorView().setSystemUiVisibility(enabled
                ? (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
                : View.SYSTEM_UI_FLAG_VISIBLE);
    }

    private void showSettings(String error) {
        resolveThemePalette();
        requestSerial++;
        hideDisplayControls();
        displayVisible = false;
        invalidateVisualReady();
        // Any pending cold-start trace is no longer relevant after entering Settings.
        startupTimings = null;
        navigationTrace = null;
        optionsEvaluationPending = false;
        optionsEvaluationSerial++;
        updateWakeFlag();
        setFullscreen(false);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        int flags = View.SYSTEM_UI_FLAG_VISIBLE;
        if (Color.red(BG)*0.2126 + Color.green(BG)*0.7152
                + Color.blue(BG)*0.0722 > 150) {
            if (android.os.Build.VERSION.SDK_INT >= 23)
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 26)
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        // Keep a verified Material Skin WebView alive off-screen. Returning
        // from Settings should not repeat the network probe and initialization.
        // Unverified or broken pages are never reused.
        if (!browserReady) destroyBrowser();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        settingsScroll = scroll;
        FrameLayout body = new FrameLayout(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(28), dp(22), dp(28), dp(28));

        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int columnWidth = Math.min(screenWidth, dp(720));
        FrameLayout.LayoutParams columnParams =
                new FrameLayout.LayoutParams(columnWidth, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        body.addView(content, columnParams);
        scroll.addView(body);
        setContentView(scroll);

        content.addView(label(getString(R.string.app_name), 28, TEXT, true));
        add(content, label("A dedicated Now Playing display for Lyrion Music Server.",
                16, SUBTEXT, false), 6, 20);
        if (error != null)
            add(content, label(error, 16, Color.rgb(255, 170, 148), false), 0, 14);

        content.addView(label("LYRION SERVER", 15, ACCENT, true));
        serverInput = input(draftServer != null ? draftServer : prefs.getString(KEY_SERVER, ""),
                "192.168.1.30:9000 or https://lyrion.local");
        serverInput.setTag("settings:server");
        add(content, framedControl(serverInput), 5, 6);
        Button discoveryButton = button("Find Lyrion servers");
        discoveryButton.setTag("settings:find_servers");
        add(content, discoveryButton, 0, 20);
        discoveryButton.setOnClickListener(v -> {
            discoveryButton.setEnabled(false);
            discoveryButton.setText("Searching the local network…");
            final EditText currentInput = serverInput;
            LyrionDiscovery.discover(this, servers -> {
                if (isFinishing() || isDestroyed() || displayVisible
                        || serverInput != currentInput) return;
                discoveryButton.setEnabled(true);
                discoveryButton.setText("Find Lyrion servers");
                if (servers.isEmpty()) {
                    new AlertDialog.Builder(this)
                            .setMessage("No servers found. Ensure this device is on the same local network, or enter the server address manually.")
                            .setPositiveButton("OK", null).show();
                    return;
                }
                String[] choices = new String[servers.size()];
                for (int i = 0; i < servers.size(); i++)
                    choices[i] = servers.get(i).toString();
                new AlertDialog.Builder(this)
                        .setTitle("Choose Lyrion server")
                        .setItems(choices, (dialog, which) -> {
                            serverInput.setText(servers.get(which).url());
                            loadPlayers();
                        }).show();
            });
        });

        content.addView(label("PLAYER", 15, ACCENT, true));
        playerSpinner = new Spinner(this);
        playerSpinner.setTag("settings:player");
        add(content, framedControl(playerSpinner), 8, 6);
        playerStatus = label("Choose a server to see its players.", 15, SUBTEXT, false);
        add(content, playerStatus, 0, 8);
        Button refreshButton = button("Refresh player list");
        refreshButton.setTag("settings:refresh_players");
        add(content, refreshButton, 0, 20);
        refreshButton.setOnClickListener(v -> loadPlayers());

        content.addView(label("APPEARANCE", 15, ACCENT, true));
        add(content, label("Theme", 15, SUBTEXT, false), 8, 0);
        themeSpinner = new Spinner(this);
        themeSpinner.setTag("settings:theme");
        add(content, framedControl(themeSpinner), 4, 8);
        bindThemeSpinner();
        add(content, label("Color", 15, SUBTEXT, false), 3, 0);
        colorUsageSpinner = new Spinner(this);
        colorUsageSpinner.setTag("settings:color_usage");
        add(content, framedControl(colorUsageSpinner), 4, 8);
        bindColorUsageSpinner();
        if (prefs.getInt(KEY_COLOR_USAGE, MaterialTheme.COLOR_COVER) == MaterialTheme.COLOR_FIXED) {
            add(content, label("Accent color", 15, SUBTEXT, false), 3, 0);
            colorSpinner = new Spinner(this);
            colorSpinner.setTag("settings:accent_color");
            add(content, framedControl(colorSpinner), 4, 8);
            bindColorSpinner();
        } else {
            colorSpinner = null;
            add(content, label(
                    prefs.getInt(KEY_COLOR_USAGE, MaterialTheme.COLOR_COVER) == MaterialTheme.COLOR_PLAYER
                        ? "Uses the color assigned to this player in Material Skin's player settings."
                        : "Accent follows Material Skin's current album cover.",
                    14, SUBTEXT, false), 0, 8);
        }
        add(content, label("Display font", 15, SUBTEXT, false), 3, 0);
        Spinner fontSpinner = new Spinner(this);
        fontSpinner.setTag("settings:" + KEY_DISPLAY_FONT);
        fontSpinner.setContentDescription("Display font");
        bindDisplayFontSpinner(fontSpinner);
        add(content, framedControl(fontSpinner), 4, 6);
        Button manageFonts=button(OnlineFontBrowser.BROWSE_LABEL);
        manageFonts.setTag("settings:manage_online_fonts");
        manageFonts.setOnClickListener(v -> openFontManager(fontSpinner));
        add(content,manageFonts,0,8);
        CheckBox backgroundCheckbox = displayCheckbox("Show background image",
                prefs.getBoolean(KEY_SHOW_BACKGROUND_IMAGE, true), KEY_SHOW_BACKGROUND_IMAGE);
        add(content, backgroundCheckbox, 0, 6);
        CheckBox animateCheckbox = displayCheckbox("Animate track changes",
                prefs.getBoolean(KEY_ANIMATE_TRACK_CHANGES, true), KEY_ANIMATE_TRACK_CHANGES);
        add(content, animateCheckbox, 0, 2);
        add(content, label("Applies smooth transitions to artwork, track information and playback progress.",
                14, SUBTEXT, false), 0, 6);
        LinearLayout coverTransitionControls = transitionSelector("Cover transition",
                KEY_COVER_TRANSITION, coverTransitionMode(), 0, new String[] {
                "Switches artwork halfway through the transition.",
                "Fades out the old cover before fading in the new cover.",
                "Smoothly blends outgoing and incoming cover artwork.",
                "Blends covers with less overlap.",
                "Slides and fades the old cover up, then slides and fades the new cover in.",
                "Shrinks and fades the old cover, then grows and fades in the new one.",
                "Blurs the old cover and sharpens the new cover while fading. May be GPU-intensive on older devices.",
                "Crossfades the covers while blurring the old cover and sharpening the new one. May cause slowdowns or crashes on some devices.",
                "Reveals the new cover from left to right. Falls back to Fade out / in on older WebViews."
        });
        add(content, coverTransitionControls, 0, 18);
        LinearLayout backgroundTransitionControls = transitionSelector("Background transition",
                KEY_BACKGROUND_TRANSITION, backgroundTransitionMode(), 0, new String[] {
                "Changes the background image halfway through the cover transition. Reduces GPU load and may improve stability on older devices.",
                "Fades out the old background, switches the image, then fades in the new background.",
                "Smoothly blends background images. May cause slowdowns or crashes on some devices.",
                "Blends the backgrounds with less overlap. May cause slowdowns or crashes on some devices.",
                "Slides and fades the background out, then in. May cause slowdowns on some devices.",
                "Shrinks and fades the old background, then grows and fades in the new one.",
                "Adds blur during fade out and in. May be GPU-intensive on older devices.",
                "Crossfades two background images with additional animated blur. May cause slowdowns or crashes on some devices.",
                "Reveals the new background from left to right. Falls back to Fade out / in on older WebViews."
        });
        add(content, backgroundTransitionControls, 0, 18);
        LinearLayout trackTransitionControls = transitionSelector("Track text transition",
                KEY_TRACK_TEXT_TRANSITION, trackTextTransitionMode(), 10, new String[] {
                "Switches track text halfway through the transition.",
                "Fades out the previous track text before fading in the new text.",
                "Smoothly blends outgoing and incoming track text.",
                "Reduces the overlap of outgoing and incoming text.",
                "Slides the old text up while fading out and the new text up while fading in.",
                "Shrinks the old text while fading out, then grows the new text from a smaller size.",
                "Blurs the old text while fading out, then sharpens the new text while fading in.",
                "Crossfades the text while blurring the old text and sharpening the new one. May be GPU-intensive on older devices.",
                "Reveals the new text from left to right. Falls back to Fade out / in on older WebViews."
        });

        add(trackTransitionControls, label("Transition duration", 15, SUBTEXT, false), 3, 0);
        Spinner durationSpinner = new Spinner(this);
        durationSpinner.setTag("settings:transition_duration");
        List<String> durationLabels = new ArrayList<>();
        int selectedDuration = 0;
        int savedDuration = transitionDuration();
        for (int i = 0; i < CoverTransition.DURATIONS_MS.length; i++) {
            int ms = CoverTransition.DURATIONS_MS[i];
            durationLabels.add((ms / 1000.0) + " s");
            if (ms == savedDuration) selectedDuration = i;
        }
        ArrayAdapter<String> durationAdapter = themedSpinnerAdapter(durationLabels);
        durationAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        durationSpinner.setAdapter(durationAdapter);
        durationSpinner.setContentDescription("Transition duration");
        durationSpinner.setSelection(selectedDuration);
        add(trackTransitionControls, framedControl(durationSpinner), 4, 8);
        add(trackTransitionControls, label("Sets the shared duration of all synchronized track transitions.",
                14, SUBTEXT, false), 0, 0);
        durationSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (pos < 0 || pos >= CoverTransition.DURATIONS_MS.length) return;
                prefs.edit().putInt(KEY_TRANSITION_DURATION, CoverTransition.DURATIONS_MS[pos]).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        add(content, trackTransitionControls, 0, 18);
        Runnable updateTransitionControls = () -> {
            boolean animate = animateCheckbox.isChecked();
            boolean background = backgroundCheckbox.isChecked();
            boolean applicable = animate && background;
            coverTransitionControls.setVisibility(animate ? View.VISIBLE : View.GONE);
            trackTransitionControls.setVisibility(animate ? View.VISIBLE : View.GONE);
            backgroundTransitionControls.setVisibility(applicable ? View.VISIBLE : View.GONE);
        };
        updateTransitionControls.run();
        animateCheckbox.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(KEY_ANIMATE_TRACK_CHANGES, checked).apply();
            updateTransitionControls.run();
        });
        backgroundCheckbox.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(KEY_SHOW_BACKGROUND_IMAGE, checked).apply();
            updateTransitionControls.run();
        });
        content.addView(label("DISPLAY", 15, ACCENT, true));
        awakeCheckbox = new CheckBox(this);
        awakeCheckbox.setTag("settings:keep_awake");
        awakeCheckbox.setText("Keep screen awake");
        awakeCheckbox.setTextColor(TEXT);
        awakeCheckbox.setTextSize(17);
        awakeCheckbox.setButtonTintList(ColorStateList.valueOf(ACCENT));
        awakeCheckbox.setBackground(focusBackground());
        awakeCheckbox.setPadding(dp(10), dp(8), dp(10), dp(8));
        awakeCheckbox.setChecked(prefs.getBoolean(KEY_KEEP_AWAKE, true));
        awakeCheckbox.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean(KEY_KEEP_AWAKE, checked).apply());
        awakeCheckbox.setEnabled(supportsAwake);
        add(content, awakeCheckbox, 5, 4);
        add(content, label(supportsAwake
                ? "Prevents Android's normal display timeout while this app is showing Now Playing. Normal power management resumes when the app is in the background."
                : "Not supported on this device: no applicable Android display was detected.",
                14, SUBTEXT, false), 0, 18);

        content.addView(label("NOW PLAYING CONTENT", 15, ACCENT, true));
        add(content, displayCheckbox("Show track number",
                prefs.getBoolean(KEY_SHOW_TRACK_NUMBER, false), KEY_SHOW_TRACK_NUMBER), 6, 2);
        add(content, displayCheckbox("Show artist context",
                prefs.getBoolean(KEY_SHOW_ARTIST_CONTEXT, true), KEY_SHOW_ARTIST_CONTEXT), 0, 2);
        technicalCheckbox = displayCheckbox("Show technical track information",
                prefs.getBoolean(KEY_SHOW_TECH_INFO, false), KEY_SHOW_TECH_INFO);
        add(content, technicalCheckbox, 0, 2);
        progressCheckbox = displayCheckbox("Show playback progress",
                prefs.getBoolean(KEY_SHOW_PROGRESS, true), KEY_SHOW_PROGRESS);
        add(content, progressCheckbox, 0, 2);
        queuePositionCheckbox = displayCheckbox("Show playlist position",
                prefs.getBoolean(KEY_SHOW_QUEUE_POSITION, true), KEY_SHOW_QUEUE_POSITION);
        add(content, queuePositionCheckbox, 0, 2);
        playerNameCheckbox = displayCheckbox("Show player name",
                prefs.getBoolean(KEY_SHOW_PLAYER_NAME, false), KEY_SHOW_PLAYER_NAME);
        add(content, playerNameCheckbox, 0, 2);
        clockCheckbox = displayCheckbox("Show date and time",
                prefs.getBoolean(KEY_SHOW_CLOCK, false), KEY_SHOW_CLOCK);
        add(content, clockCheckbox, 0, 12);
        add(content, label(configured()
                ? "Changes are saved automatically. Press Back to return to Now Playing."
                : "Options save automatically. Select a server and player, then start Now Playing.",
                14, SUBTEXT, false), 0, 16);
        returnButton = button(configured() ? "Back to Now Playing" : "Start Now Playing");
        returnButton.setTag("settings:return_to_now_playing");
        returnButton.setEnabled(configured());
        returnButton.setOnClickListener(v -> returnToNowPlaying());
        add(content, returnButton, 0, 6);
        TextView versionFooter = label(installedVersionLabel(), 14, SUBTEXT, false);
        versionFooter.setGravity(Gravity.CENTER);
        add(content, versionFooter, 18, 0);
        serverInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                requestSerial++;
                draftPlayerId = null; // A new server requires a matching player selection.
                playerOptions.clear();
                playersLoadedServer = "";
                showPlayerEntries();
                playerStatus.setText("Refresh players for this server.");
                themeCatalogServer = "";
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        showPlayerEntries();
        String settingsServer = ServerAddress.normalize(serverInput.getText().toString());
        if (settingsServer != null) {
            if (!settingsServer.equals(playersLoadedServer) || playerOptions.isEmpty()) {
                loadPlayers();
            } else {
                // Appearance changes can recreate Settings without refetching
                // players. Keep the status consistent with the restored list.
                playerStatus.setText(availablePlayersLabel(playerOptions.size()));
            }
            loadMaterialCatalog(settingsServer);
        } else if (draftServer == null) {
            discoveryButton.requestFocus();
            discoveryButton.performClick();
        }
        if (focusAfterAppearanceChange >= 0) {
            int target = focusAfterAppearanceChange;
            int scrollY = draftScrollY;
            focusAfterAppearanceChange = -1;
            View focus = target == 1 ? colorUsageSpinner
                    : target == 2 ? colorSpinner : themeSpinner;
            if (focus == null) focus = themeSpinner;
            restoreSettingsPosition(scroll, scrollY, focus, true);
        } else if (settingsSessionPositionSaved) {
            View focus = settingsSessionFocus == null ? null
                    : scroll.findViewWithTag(settingsSessionFocus);
            restoreSettingsPosition(scroll, settingsSessionScrollY, focus, false);
        }
    }

    private void rememberSettingsPosition() {
        if (settingsScroll == null || !settingsScroll.isAttachedToWindow()) return;
        settingsSessionScrollY = settingsScroll.getScrollY();
        View focused = settingsScroll.findFocus();
        Object tag = focused == null ? null : focused.getTag();
        settingsSessionFocus = tag instanceof String ? (String) tag : null;
        settingsSessionPositionSaved = true;
        // Never retain an obsolete Settings tree once Now Playing is shown.
        settingsScroll = null;
        focusAfterAppearanceChange = -1;
    }

    private void restoreSettingsPosition(ScrollView scroll, int savedY, View focus,
                                         boolean appearanceRebuild) {
        // Restore only after the new hierarchy has been measured, before its
        // first visible frame. A stale callback must not touch a later screen.
        scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if (settingsScroll != scroll || displayVisible || !scroll.isAttachedToWindow())
                    return true;
                int maxY = Math.max(0, scroll.getChildAt(0).getHeight()
                        - (scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom()));
                int y = Math.max(0, Math.min(savedY, maxY));
                // Do not let default focus on the first input pull the page
                // back to the top. On TV restore the previous control when
                // it is still visible; otherwise leave focus on the viewport.
                int descendantFocusability = scroll.getDescendantFocusability();
                scroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                scroll.setFocusableInTouchMode(true);
                scroll.requestFocus();
                scroll.setDescendantFocusability(descendantFocusability);
                if (focus != null && focus.isShown() && focus.isEnabled()
                        && (appearanceRebuild || !scroll.isInTouchMode())) {
                    Rect bounds = new Rect();
                    focus.getDrawingRect(bounds);
                    scroll.offsetDescendantRectToMyCoords(focus, bounds);
                    if (appearanceRebuild || (bounds.bottom > y && bounds.top < y + scroll.getHeight()))
                        focus.requestFocus();
                }
                scroll.scrollTo(0, y);
                return true;
            }
        });
    }

    /** Shared settings UI; semantic group-specific help is supplied by the caller. */
    private LinearLayout transitionSelector(String title, String key, String savedMode,
            int helpBottomMargin, String[] help) {
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        add(controls, label(title, 15, SUBTEXT, false), 3, 0);
        Spinner spinner = new Spinner(this);
        spinner.setTag("settings:" + key);
        spinner.setContentDescription(title);
        List<String> labels = new ArrayList<>();
        for (String effect : CoverTransition.EFFECT_LABELS) labels.add(effect);
        spinner.setAdapter(themedSpinnerAdapter(labels));
        int selected = 0;
        for (int i = 0; i < CoverTransition.EFFECT_KEYS.length; i++)
            if (CoverTransition.EFFECT_KEYS[i].equals(savedMode)) selected = i;
        spinner.setSelection(selected);
        add(controls, framedControl(spinner), 4, 8);
        TextView description = label(help[selected], 14, SUBTEXT, false);
        add(controls, description, 0, helpBottomMargin);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (pos < 0 || pos >= CoverTransition.EFFECT_KEYS.length) return;
                prefs.edit().putString(key, CoverTransition.EFFECT_KEYS[pos]).apply();
                description.setText(help[pos]);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        return controls;
    }

    private void scheduleDisplayDiagnostics(long delayMs) {
        handler.removeCallbacks(displayDiagnostics);
        handler.postDelayed(displayDiagnostics, delayMs);
    }

    private void logDisplayDiagnostics() {
        if (!resumed || isFinishing() || isDestroyed()) return;
        String actual = DisplayDiagnostics.actual(this);
        WebView view = browser;
        String nativeReport = actual
                + " webView=" + (view == null ? "unavailable" : view.getWidth() + "x" + view.getHeight());
        Log.i(DISPLAY_LOG_TAG, nativeReport);
        if (view == null || !displayVisible || !browserReady) return;
        int serial = requestSerial;
        // Numeric dimensions only: never log arbitrary page content, URLs,
        // titles, server addresses or JavaScript return strings.
        view.evaluateJavascript("(function(){var s=window.__lyrionCoverTransition;"
                + "return [window.innerWidth,window.innerHeight,window.devicePixelRatio||1,"
                + "s&&s.snapshotWidth||0,s&&s.snapshotHeight||0];})()", raw -> {
            if (browser != view || !displayVisible || !resumed || requestSerial != serial
                    || isFinishing() || isDestroyed()) return;
            try {
                JSONArray values = new JSONArray(raw);
                if (values.length() != 5) return;
                int width = values.getInt(0), height = values.getInt(1);
                double dpr = values.getDouble(2);
                int canvasWidth = values.getInt(3), canvasHeight = values.getInt(4);
                if (width <= 0 || height <= 0 || width > 32768 || height > 32768
                        || !(dpr > 0 && dpr <= 32) || canvasWidth < 0 || canvasWidth > 1024
                        || canvasHeight < 0 || canvasHeight > 1024) return;
                Log.i(DISPLAY_LOG_TAG, "viewportCss=" + width + "x" + height + " dpr=" + dpr
                        + " foregroundSnapshot=" + canvasWidth + "x" + canvasHeight);
            } catch (Exception ignored) { }
        });
    }

    <T> ArrayAdapter<T> themedSpinnerAdapter(List<T> items) {
        ArrayAdapter<T> adapter = new ArrayAdapter<T>(this,
                android.R.layout.simple_spinner_item, items) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextColor(TEXT);
                view.setTextSize(17);
                return view;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private void openFontManager(Spinner spinner) {
        DownloadedFontStore store=new DownloadedFontStore(getFilesDir());
        new OnlineFontBrowser(this,store,fontBrowserSession,new OnlineFontBrowser.Listener(){
            @Override public void removed(List<String> keys){
                if(keys.contains(prefs.getString(KEY_DISPLAY_FONT,DisplayFonts.DEFAULT)))
                    prefs.edit().putString(KEY_DISPLAY_FONT,DisplayFonts.DEFAULT).apply();
            }
            @Override public void closed(){
                bindDisplayFontSpinner(spinner);
            }
        }).show();
    }

    private void bindDisplayFontSpinner(Spinner spinner) {
        DownloadedFontStore store=new DownloadedFontStore(getFilesDir());
        List<String[]> options=new ArrayList<>();
        for(int i=0;i<DisplayFonts.KEYS.length;i++)
            options.add(new String[]{DisplayFonts.KEYS[i],DisplayFonts.LABELS[i]});
        List<DownloadedFontStore.Font> downloaded=store.installed();
        java.util.Collections.sort(downloaded,(a,b)->{
            int cmp=a.family.compareToIgnoreCase(b.family);
            return cmp==0?a.id.compareTo(b.id):cmp;
        });
        if(!downloaded.isEmpty()){
            options.add(new String[]{null,"Downloaded fonts"});
            for(DownloadedFontStore.Font font:downloaded)
                options.add(new String[]{font.key(),font.family});
        }
        List<String> labels=new ArrayList<>();
        for(String[] option:options)labels.add(option[1]);
        String saved=prefs.getString(KEY_DISPLAY_FONT,DisplayFonts.DEFAULT);
        int selected=0;
        for(int i=0;i<options.size();i++)if(saved.equals(options.get(i)[0]))selected=i;
        if(!saved.equals(options.get(selected)[0]))
            prefs.edit().putString(KEY_DISPLAY_FONT,DisplayFonts.DEFAULT).apply();
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,labels){
            @Override public boolean areAllItemsEnabled(){return downloaded.isEmpty();}
            @Override public boolean isEnabled(int position){return options.get(position)[0]!=null;}
            @Override public View getView(int position,View convertView,ViewGroup parent){
                TextView view=(TextView)super.getView(position,convertView,parent);
                view.setTextColor(TEXT);view.setTextSize(17);return view;
            }
            @Override public View getDropDownView(int position,View convertView,ViewGroup parent){
                TextView view=(TextView)super.getDropDownView(position,convertView,parent);
                boolean heading=!isEnabled(position);
                view.setTextSize(heading?13:17);
                view.setTypeface(android.graphics.Typeface.DEFAULT,heading?android.graphics.Typeface.BOLD:android.graphics.Typeface.NORMAL);
                view.setEnabled(!heading);
                view.setAlpha(heading?0.65f:1f);
                return view;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setOnItemSelectedListener(null);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> parent,View view,int pos,long id){
                if(pos<0||pos>=options.size())return;
                String key=options.get(pos)[0];
                if(key!=null)prefs.edit().putString(KEY_DISPLAY_FONT,key).apply();
                else {
                    String active=prefs.getString(KEY_DISPLAY_FONT,DisplayFonts.DEFAULT);
                    int current=0;
                    for(int i=0;i<options.size();i++)if(active.equals(options.get(i)[0]))current=i;
                    spinner.setSelection(current,false);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent){}
        });
    }

    private void bindThemeSpinner() {
        ArrayAdapter<MaterialTheme.Option> adapter = themedSpinnerAdapter(themeOptions);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        themeSpinner.setAdapter(adapter);
        String wanted = prefs.getString(KEY_THEME, MaterialTheme.DEFAULT_THEME);
        boolean found = false;
        for (MaterialTheme.Option option : themeOptions)
            if (wanted.equals(option.key)) { found = true; break; }
        if (!found && MaterialTheme.safeKey(wanted)) {
            themeOptions.add(new MaterialTheme.Option(wanted, wanted));
            adapter.notifyDataSetChanged();
        }
        for (int i=0; i<themeOptions.size(); i++)
            if (wanted.equals(themeOptions.get(i).key)) { themeSpinner.setSelection(i); break; }
        themeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                String key = themeOptions.get(pos).key;
                if (!key.equals(prefs.getString(KEY_THEME, MaterialTheme.DEFAULT_THEME))) {
                    prefs.edit().putString(KEY_THEME, key).apply();
                    appearanceChanged(0);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void bindColorUsageSpinner() {
        List<String> modes = new ArrayList<>();
        modes.add("For all players");
        modes.add("From current cover (all players)");
        modes.add("Per player");
        ArrayAdapter<String> adapter = themedSpinnerAdapter(modes);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        colorUsageSpinner.setAdapter(adapter);
        int wanted = prefs.getInt(KEY_COLOR_USAGE, MaterialTheme.COLOR_COVER);
        colorUsageSpinner.setSelection(Math.max(0, Math.min(2, wanted)));
        colorUsageSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (pos != prefs.getInt(KEY_COLOR_USAGE, MaterialTheme.COLOR_COVER)) {
                    prefs.edit().putInt(KEY_COLOR_USAGE, pos).apply();
                    appearanceChanged(1);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void bindColorSpinner() {
        ArrayAdapter<MaterialTheme.ColorOption> adapter = themedSpinnerAdapter(colorOptions);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        colorSpinner.setAdapter(adapter);
        String wanted = prefs.getString(KEY_COLOR, MaterialTheme.DEFAULT_COLOR);
        boolean found = false;
        for (MaterialTheme.ColorOption option : colorOptions)
            if (wanted.equals(option.key)) { found = true; break; }
        if (!found && MaterialTheme.safeKey(wanted)) {
            colorOptions.add(new MaterialTheme.ColorOption(wanted, wanted, "#1976d2", "#82b1ff"));
            adapter.notifyDataSetChanged();
        }
        for (int i=0; i<colorOptions.size(); i++)
            if (wanted.equals(colorOptions.get(i).key)) { colorSpinner.setSelection(i); break; }
        colorSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                String key = colorOptions.get(pos).key;
                if (!key.equals(prefs.getString(KEY_COLOR, MaterialTheme.DEFAULT_COLOR))) {
                    prefs.edit().putString(KEY_COLOR, key).apply();
                    appearanceChanged(2);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    /** Re-create controls to reflect the new native palette, without losing unsaved server edits. */
    private void appearanceChanged(int focus) {
        if (serverInput != null) draftServer = serverInput.getText().toString();
        if (playerSpinner != null) {
            int pos = playerSpinner.getSelectedItemPosition();
            if (pos > 0 && pos <= playerOptions.size()) draftPlayerId = playerOptions.get(pos - 1).id;
        }
        draftScrollY = settingsScroll == null ? 0 : settingsScroll.getScrollY();
        focusAfterAppearanceChange = focus;
        handler.post(() -> {
            if (!displayVisible && !isFinishing()) showSettings(null);
        });
    }

    private void loadMaterialCatalog(String server) {
        if (server.equals(themeCatalogServer) || server.equals(themeCatalogPending)) return;
        themeCatalogPending = server;
        MaterialSkinCatalog.fetch(server, result -> {
            if (!server.equals(themeCatalogPending) || isFinishing() || isDestroyed())
                return;
            themeCatalogPending = "";
            themeCatalogServer = server;
            themeOptions.clear();
            themeOptions.addAll(MaterialTheme.mergedThemes(result.themes));
            colorOptions.clear();
            colorOptions.addAll(MaterialTheme.builtInColors());
            for (MaterialTheme.ColorOption extra : result.colors) {
                boolean exists = false;
                for (MaterialTheme.ColorOption standard : colorOptions)
                    if (standard.key.equals(extra.key)) { exists = true; break; }
                if (!exists) colorOptions.add(extra);
            }
            if (!prefs.contains(KEY_THEME) && result.defaults != null) {
                String theme = result.defaults.optString("theme", MaterialTheme.DEFAULT_THEME);
                String color = result.defaults.optString("color", MaterialTheme.DEFAULT_COLOR);
                if (theme.endsWith("-colored"))
                    theme = theme.substring(0, theme.length() - "-colored".length());
                if (MaterialTheme.safeKey(theme) && MaterialTheme.safeKey(color)) {
                    prefs.edit().putString(KEY_THEME, theme).putString(KEY_COLOR, color)
                            .apply();
                    appearanceChanged(0);
                    return;
                }
            }
            if (!displayVisible && themeSpinner != null && server.equals(
                    ServerAddress.normalize(serverInput.getText().toString()))) {
                bindThemeSpinner();
                if (colorSpinner != null) bindColorSpinner();
            }
        });
    }

    private void showPlayerEntries() {
        if (playerSpinner == null) return;
        List<String> labels = new ArrayList<>();
        labels.add("Select a player…");
        for (LyrionPlayers.Player p : playerOptions) labels.add(p.toString());
        ArrayAdapter<String> adapter =
                new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        playerSpinner.setAdapter(adapter);
        playerSpinner.setEnabled(!playerOptions.isEmpty());

        String server = ServerAddress.normalize(serverInput.getText().toString());
        // Never silently reselect a player from the previous server when the
        // user is editing the server address. Preserve only matching drafts.
        String wanted = draftPlayerId != null ? draftPlayerId
                : server != null && server.equals(prefs.getString(KEY_SERVER, ""))
                    ? prefs.getString(KEY_PLAYER, "") : "";
        for (int i = 0; i < playerOptions.size(); i++) {
            if (playerOptions.get(i).id.equals(wanted)) {
                playerSpinner.setSelection(i + 1);
                break;
            }
        }
        playerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                persistValidPlayerSelection(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {
                updateReturnButton();
            }
        });
        updateReturnButton();
    }

    /** Commit the connection atomically, only after a matching player was found. */
    private void persistValidPlayerSelection(int pos) {
        String server = ServerAddress.normalize(serverInput.getText().toString());
        String playerId = SettingsConnection.validPlayerId(
                serverInput.getText().toString(), playersLoadedServer, playerOptions, pos);
        if (playerId != null) {
            if (!server.equals(prefs.getString(KEY_SERVER, ""))
                    || !playerId.equals(prefs.getString(KEY_PLAYER, ""))) {
                prefs.edit().putString(KEY_SERVER, server)
                        .putString(KEY_PLAYER, playerId).apply();
            }
            draftPlayerId = playerId;
        }
        updateReturnButton();
    }

    private void updateReturnButton() {
        if (returnButton != null) returnButton.setEnabled(configured());
    }

    private static String availablePlayersLabel(int count) {
        return count == 1 ? "1 player available" : count + " players available";
    }

    private void loadPlayers() {
        String server = ServerAddress.normalize(serverInput.getText().toString());
        if (server == null) {
            playerStatus.setText("Enter a valid server hostname or IP address.");
            return;
        }
        int serial = ++requestSerial;
        playersLoadedServer = "";
        playerOptions.clear();
        showPlayerEntries();
        playerStatus.setText("Loading players…");
        final EditText currentInput = serverInput;
        LyrionPlayers.fetch(server, (players, error) -> {
            if (isFinishing() || isDestroyed() || displayVisible
                    || serial != requestSerial || serverInput != currentInput) return;
            if (error != null) {
                playerStatus.setText("Player lookup failed: " + error);
                return;
            }
            playerOptions.addAll(players);
            playersLoadedServer = server;
            showPlayerEntries();
            if (players.isEmpty()) {
                playerStatus.setText("No players found on this server.");
                return;
            }
            playerStatus.setText(availablePlayersLabel(players.size()));
        });
    }

    /** Return with persisted options, preserving the last valid connection. */
    private String backgroundTransitionMode() {
        String saved = prefs.getString(KEY_BACKGROUND_TRANSITION, "sync");
        String normalized = CoverTransition.normalizeMode(saved);
        if (!normalized.equals(saved))
            prefs.edit().putString(KEY_BACKGROUND_TRANSITION, normalized).apply();
        return normalized;
    }

    private String coverTransitionMode() {
        return CoverTransition.normalizeCoverMode(prefs.getString(KEY_COVER_TRANSITION, "crossfade"));
    }

    private String trackTextTransitionMode() {
        return CoverTransition.normalizeTextMode(prefs.getString(KEY_TRACK_TEXT_TRANSITION, "crossfade"));
    }

    private int transitionDuration() {
        return CoverTransition.normalizeDuration(prefs.getInt(KEY_TRANSITION_DURATION, CoverTransition.DEFAULT_DURATION_MS));
    }

    private void returnToNowPlaying() {
        if (!configured()) {
            Toast.makeText(this, "Select a server and player first.", Toast.LENGTH_SHORT).show();
            return;
        }
        String entered = ServerAddress.normalize(serverInput.getText().toString());
        if (!prefs.getString(KEY_SERVER, "").equals(entered)) {
            Toast.makeText(this, "Server change not applied; using the last working connection.",
                    Toast.LENGTH_LONG).show();
        }
        showDisplay();
    }

    private void showDisplay() {
        if (!configured()) { showSettings("Configure a server and player first."); return; }
        rememberSettingsPosition();
        draftServer = null;
        draftPlayerId = null;
        requestSerial++;
        displayVisible = true;
        invalidateVisualReady();
        hideDisplayControls();
        setFullscreen(true);
        updateWakeFlag();
        scheduleDisplayDiagnostics(2500);

        String server = ServerAddress.normalize(prefs.getString(KEY_SERVER, ""));
        String player = prefs.getString(KEY_PLAYER, "");
        String theme = prefs.getString(KEY_THEME, MaterialTheme.DEFAULT_THEME);
        String color = prefs.getString(KEY_COLOR, MaterialTheme.DEFAULT_COLOR);
        if (!MaterialTheme.safeKey(color)) color = MaterialTheme.DEFAULT_COLOR;
        String nextUrl = server + "/material/np-only?player=" + Uri.encode(player)
                + "&theme=" + MaterialTheme.urlTheme(theme) + "," + color;
        String nextOptions = displayOptionsScript();

        NowPlayingReturnPolicy.Action action = NowPlayingReturnPolicy.decide(
                browserReady && browser != null && displayRoot != null && displayLoading != null,
                browserServer, server, activeUrl, nextUrl, appliedOptionsScript, nextOptions);
        if (action != NowPlayingReturnPolicy.Action.RECONNECT) {
            // The same trusted server and already-initialized WebView are still
            // available. Reattach its original view hierarchy without probing.
            displayRoot.setBackgroundColor(BG);
            displayLoading.setBackgroundColor(BG);
            browser.setBackgroundColor(BG);
            updatePlayerSwitchLabel();
            setContentView(displayRoot);
            if (action == NowPlayingReturnPolicy.Action.REUSE) {
                displayLoading.setVisibility(View.GONE);
                CoverTransition.configure(this, browser, backgroundTransitionMode(), trackTextTransitionMode(), coverTransitionMode(), transitionDuration(),
                        prefs.getBoolean(KEY_ANIMATE_TRACK_CHANGES, true));
            } else if (action == NowPlayingReturnPolicy.Action.APPLY_OPTIONS) {
                // CSS-only changes take effect in place. Material's own
                // origin-local preference changes can request one reload.
                displayLoading.setText("Applying display settings…");
                displayLoading.setVisibility(View.VISIBLE);
                browserReady = false;
                verifyMaterialDisplay(browser, displayLoading, 4);
            } else {
                // Theme or selected player changed: navigate within the SAME
                // trusted origin, keeping the existing WebView and its security
                // client, but let Material Skin initialize the new page.
                activeUrl = nextUrl;
                browserReady = false;
                displayLoading.setText("Connecting to Lyrion…");
                displayLoading.setVisibility(View.VISIBLE);
                browser.loadUrl(activeUrl);
            }
            return;
        }

        destroyBrowser();
        activeUrl = nextUrl;
        startupTimings = new StartupTimings(SystemClock.elapsedRealtime());
        navigationTrace = new WebViewNavigationTrace();
        // Cold starts and server-origin changes still use the verified probe.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        TextView loading = label("Connecting to Lyrion…", 18, TEXT, false);
        loading.setGravity(Gravity.CENTER);
        loading.setBackgroundColor(BG);
        root.addView(loading, new FrameLayout.LayoutParams(-1, -1));
        displayRoot = root;
        displayLoading = loading;
        setContentView(root);

        final int serial = requestSerial;
        final StartupTimings timings = startupTimings;
        // Keep the existing overlap of server preflight and empty WebView
        // preparation. No artificial wait or extra launch stages are needed.
        timings.probeStarted(SystemClock.elapsedRealtime());
        MaterialSkinProbe.check(activeUrl, result -> {
            if (serial != requestSerial || !displayVisible || isFinishing() || isDestroyed()
                    || browser == null || startupTimings != timings)
                return;
            timings.probeFinished(SystemClock.elapsedRealtime());
            if (result.status != MaterialSkinProbe.Status.AVAILABLE) {
                materialProbeFailed(result);
                return;
            }
            long navigationStart = SystemClock.elapsedRealtime();
            timings.navigationStarted(navigationStart);
            if (navigationTrace != null) {
                navigationTrace.navigationStarted(navigationStart);
            }
            browser.loadUrl(activeUrl);
        });
        timings.webViewStarted(SystemClock.elapsedRealtime());
        prepareNowPlayingWebView(root, loading);
        timings.webViewPrepared(SystemClock.elapsedRealtime());
    }

    private void prepareNowPlayingWebView(FrameLayout root, TextView loading) {
        final String trustedServer = ServerAddress.normalize(prefs.getString(KEY_SERVER, ""));
        browserServer = trustedServer;
        browserReady = false;
        browser = new WebView(this);
        browser.setBackgroundColor(BG);
        browser.setFocusable(false);
        browser.setFocusableInTouchMode(false);
        browser.setOnTouchListener((v, event) -> true); // Prevent any WebView interaction.
        browser.setLongClickable(false);
        browser.setVerticalScrollBarEnabled(false);
        browser.setHorizontalScrollBarEnabled(false);
        WebSettings settings = browser.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        // Keep the opaque native loading view *above* the WebView until the
        // actual Material Skin page is verified. No raw HTTP error is exposed.
        root.addView(browser, 0, new FrameLayout.LayoutParams(-1, -1));
        browser.setWebViewClient(new WebViewClient() {
            // Serve only the packaged font files from the trusted Material
            // origin. Do not enable file access, CORS or external networking.
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,
                    WebResourceRequest request) {
                if (request.isForMainFrame() || !"GET".equals(request.getMethod())) return null;
                return bundledFontResponse(trustedServer, request.getUrl().toString());
            }
            @SuppressWarnings("deprecation")
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                return bundledFontResponse(trustedServer, url);
            }
            // Material Skin is view-only. Never let its page navigate the main
            // frame to another origin, including via a JavaScript redirect.
            @Override public boolean shouldOverrideUrlLoading(WebView view,
                    WebResourceRequest request) {
                return request.isForMainFrame()
                        && !ServerAddress.isAllowedMaterialNavigation(
                                trustedServer, request.getUrl().toString());
            }
            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !ServerAddress.isAllowedMaterialNavigation(trustedServer, url);
            }
            @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (browser != view || !displayVisible) return;
                invalidateVisualReady();
                optionsEvaluationPending = false;
                optionsEvaluationSerial++;

                boolean stub = isNowPlayingStub(url);
                boolean trusted = ServerAddress.isAllowedMaterialNavigation(
                        trustedServer, url);
                if (navigationTrace != null)
                    navigationTrace.pageStarted(SystemClock.elapsedRealtime(), stub);

                if (!trusted) {
                    view.stopLoading();
                    connectionFailed("Blocked navigation outside this Lyrion server.");
                    return;
                }
            }
            @android.annotation.TargetApi(23)
            @Override public void onPageCommitVisible(WebView view, String url) {
                if (Build.VERSION.SDK_INT < 23 || browser != view || !displayVisible
                        || isNowPlayingStub(url)) return;
                final WebViewNavigationTrace trace = navigationTrace;
                if (trace == null) return;
                trace.pageCommitted(SystemClock.elapsedRealtime(), false);
                final int pageNumber = trace.currentPageCount();
                final int serial = requestSerial;
                // Read-only snapshot. It may be delivered after onPageFinished,
                // which is recorded separately; we never reveal the display
                // or apply options early based on this probe.
                view.evaluateJavascript(WebViewCommitProbe.javascript(), raw -> {
                    if (browser == view && displayVisible && requestSerial == serial
                            && navigationTrace == trace && trace.currentPageCount() == pageNumber)
                        trace.commitProbeCompleted(SystemClock.elapsedRealtime(),
                                WebViewCommitProbe.parse(raw));
                });
                // Still record onPageCommitVisible for diagnostics only;
                // the experiment no longer depends on this late callback.
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (browser != view || !displayVisible) return;
                // Theme/color are set via Material Skin's supported URL parameter.
                // The separate "colorUsage" preference must be stored in the
                // same origin as Material Skin, then loaded once more if changed.
                // /np-only is a small JavaScript redirect page, not the actual
                // Material display. Wait until its destination has loaded.
                boolean stub = isNowPlayingStub(url);
                if (navigationTrace != null)
                    navigationTrace.pageFinished(SystemClock.elapsedRealtime(), stub);
                if (stub) return;
                // Only the fully loaded Material Skin document can become ready.
                verifyMaterialDisplay(view, loading, 4);
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                                       WebResourceResponse response) {
                if (browser != view || !displayVisible || request == null
                        || !request.isForMainFrame()) return;
                int status = response.getStatusCode();
                // The preflight succeeded, so a later HTTP error does not
                // prove Material Skin is absent. Report a load failure instead.
                connectionFailed("Material Skin's Now Playing page returned HTTP "
                        + status + ". Please retry.");
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request,
                                                  WebResourceError error) {
                if (request != null && request.isForMainFrame())
                    connectionFailed("Unable to load Now Playing. Check the server address and network.");
            }
            @SuppressWarnings("deprecation")
            @Override public void onReceivedError(WebView view, int code, String message,
                                                  String failingUrl) {
                if (activeUrl != null && activeUrl.equals(failingUrl))
                    connectionFailed("Unable to connect to Lyrion: " + message);
            }
        });

        gearButton = new ImageButton(this);
        gearButton.setImageResource(R.drawable.ic_gear);
        gearButton.setColorFilter(Color.WHITE);
        gearButton.setContentDescription(getString(R.string.open_settings));
        styleDisplayControl(gearButton);
        gearButton.setOnClickListener(v -> openSettingsFromDisplay());

        playerSwitchButton = new Button(this);
        playerSwitchButton.setTag("display:player-switch");
        playerSwitchButton.setAllCaps(false);
        playerSwitchButton.setSingleLine(true);
        playerSwitchButton.setEllipsize(TextUtils.TruncateAt.END);
        playerSwitchButton.setMaxWidth(dp(196));
        playerSwitchButton.setTextSize(16);
        playerSwitchButton.setTextColor(Color.WHITE);
        playerSwitchButton.setPaddingRelative(dp(16), 0, dp(16), 0);
        Drawable switchIcon = getDrawable(R.drawable.ic_switch_player);
        switchIcon.setBounds(0, 0, dp(20), dp(20));
        playerSwitchButton.setCompoundDrawablesRelative(null, null, switchIcon, null);
        playerSwitchButton.setCompoundDrawablePadding(dp(8));
        updatePlayerSwitchLabel();
        styleDisplayControl(playerSwitchButton);
        playerSwitchButton.setOnClickListener(v -> showPlayerPicker());

        displayControls = new LinearLayout(this);
        displayControls.setVisibility(View.GONE);
        displayControls.addView(playerSwitchButton, new LinearLayout.LayoutParams(-2, dp(56)));
        LinearLayout.LayoutParams gearParams = new LinearLayout.LayoutParams(dp(56), dp(56));
        gearParams.setMarginStart(dp(8));
        displayControls.addView(gearButton, gearParams);
        FrameLayout.LayoutParams controlsParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        controlsParams.setMargins(dp(22), dp(22), dp(22), 0);
        root.addView(displayControls, controlsParams);
        // Deliberately do NOT load the page here: the probe callback is the
        // single gate that authorizes navigation to the trusted Lyrion URL.
    }

    /**
     * The preflight proved the plugin endpoint exists. Give a cold WebView
     * several chances to initialize before reporting a display load failure.
     */
    private static boolean isNowPlayingStub(String url) {
        String path = Uri.parse(url).getPath();
        return path != null && (path.endsWith("/np-only")
                || path.endsWith("/np-only.html"));
    }

    WebResourceResponse bundledFontResponse(String trustedServer, String url) {
        if (!ServerAddress.isAllowedMaterialNavigation(trustedServer, url)) return null;
        Uri uri = Uri.parse(url);
        if (uri.getEncodedQuery() != null || uri.getEncodedFragment() != null) return null;
        String requestPath = uri.getEncodedPath();
        String path = DisplayFonts.assetForPath(requestPath);
        boolean online = requestPath != null && requestPath.startsWith(DownloadedFontStore.URL_PREFIX);
        if (path == null && !online) return null;
        try {
            if (online) {
                java.io.InputStream data = new DownloadedFontStore(getFilesDir()).open(requestPath);
                if (data == null) throw new java.io.IOException("Missing downloaded font");
                return new WebResourceResponse(requestPath.endsWith(".woff2")?"font/woff2":"font/woff",null,data);
            }
            return new WebResourceResponse("font/ttf", null, getAssets().open(path));
        } catch (java.io.IOException e) {
            // A missing bundled file must not cause a network request.
            return new WebResourceResponse("font/ttf", null, 404, "Not Found",
                    java.util.Collections.emptyMap(), new java.io.ByteArrayInputStream(new byte[0]));
        }
    }

    private String displayOptionsScript() {
        String key = prefs.getString(KEY_DISPLAY_FONT, DisplayFonts.DEFAULT);
        String onlineCss = new DownloadedFontStore(getFilesDir()).css(key);
        return NowPlayingDisplayOptions.scriptWithFontCss(
                prefs.getInt(KEY_COLOR_USAGE, MaterialTheme.COLOR_COVER),
                prefs.getBoolean(KEY_SHOW_PROGRESS, true),
                prefs.getBoolean(KEY_SHOW_TECH_INFO, false),
                prefs.getBoolean(KEY_SHOW_QUEUE_POSITION, true),
                prefs.getBoolean(KEY_SHOW_CLOCK, false),
                prefs.getBoolean(KEY_SHOW_PLAYER_NAME, false),
                prefs.getBoolean(KEY_SHOW_TRACK_NUMBER, false),
                prefs.getBoolean(KEY_SHOW_BACKGROUND_IMAGE, true),
                prefs.getBoolean(KEY_SHOW_ARTIST_CONTEXT, true),
                key, onlineCss);
    }

    /**
     * Verify Material Skin after onPageFinished. API 23+ also waits for
     * its visual-state callback before removing the native loading overlay.
     */
    private void verifyMaterialDisplay(WebView view, TextView loading,
            int retriesRemaining) {
        if (browser != view || !displayVisible || visualReadyPending
                || browserReady || optionsEvaluationPending) return;
        optionsEvaluationPending = true;
        final long evalSerial = ++optionsEvaluationSerial;
        final long generation = visualReadyGeneration;
        String javascript = displayOptionsScript();
        final WebViewNavigationTrace trace = navigationTrace;
        if (trace != null) trace.optionsEvaluationStarted(SystemClock.elapsedRealtime());
        view.evaluateJavascript(TimedDisplayOptions.wrap(javascript), raw -> {
            if (generation != visualReadyGeneration || evalSerial != optionsEvaluationSerial
                    || browser != view || !displayVisible
                    || isFinishing() || isDestroyed()) return;
            optionsEvaluationPending = false;
            TimedDisplayOptions.Result result = TimedDisplayOptions.parse(raw);
            if (trace != null && navigationTrace == trace)
                trace.optionsEvaluationFinished(SystemClock.elapsedRealtime(),
                        result.status == TimedDisplayOptions.Status.RELOAD,
                        result.scriptMicros);
            if (result.status == TimedDisplayOptions.Status.RELOAD) return;
            if (result.status == TimedDisplayOptions.Status.READY) {
                appliedOptionsScript = javascript;
                if (startupTimings != null)
                    startupTimings.domReady(SystemClock.elapsedRealtime());
                beginVisualReady(view, loading);
            } else if (retriesRemaining > 0) {
                handler.postDelayed(() -> {
                    if (generation == visualReadyGeneration)
                        verifyMaterialDisplay(view, loading, retriesRemaining - 1);
                }, 500L);
            } else {
                connectionFailed("Lyrion responded, but the Material Skin Now Playing "
                        + "display did not finish loading. Please retry.");
            }
        });
    }

    private void invalidateVisualReady() {
        visualReadyGeneration++;
        visualReadyPending = false;
    }

    private void beginVisualReady(WebView view, TextView loading) {
        if (visualReadyPending || browser != view || !displayVisible) return;
        final long generation = ++visualReadyGeneration;
        visualReadyPending = true;
        if (!WebViewReadinessPolicy.supportsVisualState(Build.VERSION.SDK_INT)) {
            // Android 5.1 (API 22): retain the original JavaScript-only path.
            completeVisualReady(view, loading, generation, "api22");
            return;
        }
        // Avoid a stuck loading screen if an older/vendor WebView never calls
        // us back. The timeout is marked clearly so benchmarks cannot count it
        // as a confirmed visual-state commit.
        handler.postDelayed(() -> completeVisualReady(
                view, loading, generation, "timeout"), VISUAL_READY_TIMEOUT_MS);
        WebViewApi23.requestVisualState(view, generation, requestId -> {
            if (requestId == generation)
                completeVisualReady(view, loading, generation, "callback");
        });
    }

    private void completeVisualReady(WebView view, TextView loading, long generation,
            String visualState) {
        if (!visualReadyPending || visualReadyGeneration != generation
                || browser != view || !displayVisible || isFinishing() || isDestroyed())
            return;
        invalidateVisualReady(); // Only the first callback/timeout can complete.
        browserReady = true;
        loading.setVisibility(View.GONE);
        long readyAt = SystemClock.elapsedRealtime();
        if (startupTimings != null) {
            startupTimings.visualReady(readyAt, visualState);
            Log.i(STARTUP_LOG_TAG, startupTimings.report("ready", readyAt));
            startupTimings = null;
        }
        if (navigationTrace != null) {
            final WebViewNavigationTrace completed = navigationTrace;
            navigationTrace = null;
            Log.i(STARTUP_DETAIL_LOG_TAG, completed.report("ready", readyAt));
            // Passive, asynchronous snapshot AFTER revealing the real display.
            // Do not hold the loading overlay for any diagnostic evaluation.
            final int serial = requestSerial;
            view.evaluateJavascript(WebViewPagePerformance.javascript(), raw -> {
                if (browser == view && displayVisible && requestSerial == serial
                        && !isFinishing() && !isDestroyed())
                    Log.i(STARTUP_DETAIL_LOG_TAG, WebViewPagePerformance.report(raw));
            });
        }
        sampleWebPalette(view, null);
        scheduleDisplayDiagnostics(2500);
        // Optional enhancement: never make startup readiness depend on artwork.
        CoverTransition.configure(this, view, backgroundTransitionMode(), trackTextTransitionMode(), coverTransitionMode(), transitionDuration(),
                prefs.getBoolean(KEY_ANIMATE_TRACK_CHANGES, true));
        if (!TextUtils.equals(browserServer, displayPlayersServer)) loadDisplayPlayers(false);
    }

    private void materialProbeFailed(MaterialSkinProbe.Result result) {
        if (result.status == MaterialSkinProbe.Status.MISSING) {
            materialMissing();
        } else if (result.status == MaterialSkinProbe.Status.UNEXPECTED_PAGE) {
            connectionFailed("The Lyrion server returned an unexpected page instead "
                    + "of Material Skin's Now Playing display. Check that Material Skin "
                    + "is enabled and select Retry.");
        } else if (result.status == MaterialSkinProbe.Status.TIMEOUT) {
            connectionFailed("The Lyrion server did not respond in time. "
                    + "It may still be starting up. Please retry.");
        } else if (result.status == MaterialSkinProbe.Status.UNAUTHORIZED) {
            connectionFailed("Access to the Now Playing page was denied (HTTP "
                    + result.httpCode + "). Check the Lyrion server's authentication settings.");
        } else if (result.status == MaterialSkinProbe.Status.HTTP_ERROR) {
            connectionFailed("Unable to load the Now Playing page (HTTP "
                    + result.httpCode + "). Check the Lyrion server.");
        } else {
            connectionFailed("Could not contact the Lyrion server. Check the address and network.");
        }
    }

    private void materialMissing() {
        displayProblem("Material Skin unavailable",
                "The Lyrion server is reachable, but the Material Skin Now Playing page "
                + "is unavailable. Install or enable Material Skin under Lyrion's "
                + "Settings > Plugins, then select Retry.");
    }

    private void connectionFailed(String message) {
        displayProblem("Lyrion connection problem", message);
    }

    private void displayProblem(String title, String message) {
        if (!displayVisible || isFinishing()) return;
        // A page that reported an HTTP/network/render failure is no longer a
        // verified reuse candidate. Retry/Settings must take the guarded path.
        browserReady = false;
        displayVisible = false;
        hideDisplayControls();
        invalidateVisualReady();
        if (startupTimings != null) {
            Log.i(STARTUP_LOG_TAG, startupTimings.report(
                    "error", SystemClock.elapsedRealtime()));
            startupTimings = null;
        }
        if (navigationTrace != null) {
            Log.i(STARTUP_DETAIL_LOG_TAG,
                    navigationTrace.report("error", SystemClock.elapsedRealtime()));
            navigationTrace = null;
        }
        // WebViewClient may call us from one of the renderer callbacks.
        // Never destroy that same WebView synchronously inside its callback:
        // defer cleanup by one UI message, and only destroy the failed view.
        // A retry will use a fresh origin-restricted WebView.
        final WebView failed = browser;
        if (failed != null) {
            handler.post(() -> {
                if (!displayVisible && browser == failed) destroyBrowser();
            });
        }
        updateWakeFlag();
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Retry", (d, which) -> showDisplay())
                .setNeutralButton("Settings", (d, which) -> showSettings(null))
                .setNegativeButton("Exit", (d, which) -> finish())
                .setCancelable(false).show();
    }

    /** Fast, softly decelerating fade-in; slower, unobtrusive fade-out. */
    private void revealGear() {
        if (!displayVisible || displayControls == null) return;
        handler.removeCallbacks(hideGear);
        LinearLayout gear = displayControls;
        boolean hidden = gear.getVisibility() != View.VISIBLE;
        gear.animate().cancel();
        if (hidden) {
            gear.setAlpha(0f);
            gear.setTranslationY(-dp(8));
            gear.setScaleX(0.94f);
            gear.setScaleY(0.94f);
            gear.setVisibility(View.VISIBLE);
        }
        gear.animate().alpha(0.94f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(GEAR_FADE_IN_MS)
                .setInterpolator(new DecelerateInterpolator(1.7f)).start();
        if (playerPicker == null) handler.postDelayed(hideGear, GEAR_VISIBLE_MS);
        loadDisplayPlayers(false);
    }

    private void fadeGearOut() {
        LinearLayout gear = displayControls;
        if (gear == null || gear.getVisibility() != View.VISIBLE) return;
        gear.animate().cancel();
        gear.animate().alpha(0f).translationY(-dp(6))
                .scaleX(0.97f).scaleY(0.97f)
                .setDuration(GEAR_FADE_OUT_MS)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .withEndAction(() -> {
                    if (displayControls == gear && gear.getAlpha() < 0.01f)
                        gear.setVisibility(View.GONE);
                }).start();
    }

    private void styleDisplayControl(View control) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.argb(192, 12, 17, 24));
        shape.setCornerRadius(dp(29));
        int inset = dp(2);
        GradientDrawable outline = new GradientDrawable();
        outline.setColor(Color.TRANSPARENT);
        outline.setCornerRadius(dp(29) - inset);
        outline.setStroke(dp(2), new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}}, new int[]{ACCENT, Color.TRANSPARENT}));
        LayerDrawable background = new LayerDrawable(new Drawable[]{shape, outline});
        background.setLayerInset(1, inset, inset, inset, inset);
        control.setStateListAnimator(null);
        control.setElevation(0f);
        control.setTranslationZ(0f);
        control.setClipToOutline(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) control.setDefaultFocusHighlightEnabled(false);
        control.setBackground(background);
        control.setFocusable(true);
        control.setFocusableInTouchMode(false);
        control.setOnFocusChangeListener((view, focused) -> {
            if (focused) revealGear();
        });
    }

    private void hideDisplayControls() {
        handler.removeCallbacks(hideGear);
        if (displayControls != null) {
            displayControls.animate().cancel();
            displayControls.setVisibility(View.GONE);
        }
        if (playerPicker != null) {
            AlertDialog picker = playerPicker;
            playerPicker = null;
            picker.dismiss();
        }
    }

    private void updatePlayerSwitchLabel() {
        if (playerSwitchButton == null) return;
        String playerId = prefs.getString(KEY_PLAYER, "");
        List<LyrionPlayers.Player> options = TextUtils.equals(browserServer, displayPlayersServer)
                ? displayPlayers : TextUtils.equals(browserServer, playersLoadedServer)
                    ? playerOptions : Collections.emptyList();
        for (LyrionPlayers.Player player : options) {
            if (player.id.equals(playerId) && !player.name.isEmpty() && !player.name.equals(player.id)) {
                playerSwitchButton.setText(player.name);
                playerSwitchButton.setContentDescription("Switch player: " + player.name);
                return;
            }
        }
        playerSwitchButton.setText("Players");
        playerSwitchButton.setContentDescription("Switch player");
    }

    private void loadDisplayPlayers(boolean refresh) {
        String server = browserServer;
        if (server == null || !displayVisible) return;
        int serial = requestSerial;
        if (playerLookupSerial == serial && (playerLookupPending || !refresh)) return;
        playerLookupSerial = serial;
        playerLookupPending = true;
        playerLookupError = null;
        updatePlayerPicker();
        LyrionPlayers.fetch(server, (players, error) -> {
            if (isFinishing() || isDestroyed() || !displayVisible || serial != requestSerial
                    || !server.equals(browserServer)) return;
            playerLookupPending = false;
            playerLookupError = error;
            if (error == null) {
                displayPlayersServer = server;
                displayPlayers = players;
                updatePlayerSwitchLabel();
            }
            updatePlayerPicker();
        });
    }

    private void showPlayerPicker() {
        if (!displayVisible || browserServer == null || playerPicker != null) return;
        handler.removeCallbacks(hideGear);
        AlertDialog picker = new AlertDialog.Builder(this).setTitle("Switch player")
                .setSingleChoiceItems(new String[0], -1, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        playerPicker = picker;
        picker.setOnKeyListener((dialog, key, event) -> {
            if (key != KeyEvent.KEYCODE_MENU) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                picker.dismiss();
                openSettingsFromDisplay();
            }
            return true;
        });
        picker.setOnDismissListener(dialog -> {
            if (playerPicker != picker) return;
            playerPicker = null;
            if (displayVisible && displayControls != null && displayControls.isShown()) revealGear();
        });
        picker.show();
        styleSettingsDialogButton(picker.getButton(AlertDialog.BUTTON_NEGATIVE));
        loadDisplayPlayers(true);
        updatePlayerPicker();
    }

    private void updatePlayerPicker() {
        AlertDialog picker = playerPicker;
        if (picker == null || !picker.isShowing()) return;
        ListView choices = picker.getListView();
        if (playerLookupPending || playerLookupError != null || displayPlayers.isEmpty()) {
            picker.setTitle(playerLookupPending ? "Loading players…" : playerLookupError != null
                    ? "Could not load players" : "No players available");
            choices.setOnItemClickListener(null);
            choices.setAdapter(null);
            return;
        }
        picker.setTitle("Switch player");
        String activePlayer = prefs.getString(KEY_PLAYER, "");
        List<LyrionPlayers.Player> options = displayPlayers;
        int selected = -1;
        List<String> names = new ArrayList<>();
        for (LyrionPlayers.Player player : options) {
            if (player.id.equals(activePlayer)) selected = names.size();
            names.add(player.toString());
        }
        choices.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice, names));
        choices.clearChoices();
        if (selected >= 0) {
            choices.setItemChecked(selected, true);
            choices.setSelection(selected);
        }
        String server = browserServer;
        int serial = requestSerial;
        choices.setOnItemClickListener((parent, view, position, id) -> {
            if (playerPicker != picker || !picker.isShowing() || !displayVisible || serial != requestSerial
                || !TextUtils.equals(server, ServerAddress.normalize(prefs.getString(KEY_SERVER, "")))
                || !activePlayer.equals(prefs.getString(KEY_PLAYER, ""))) return;
            String nextPlayer = options.get(position).id;
            picker.dismiss();
            if (nextPlayer.equals(activePlayer)) return;
            prefs.edit().putString(KEY_PLAYER, nextPlayer).apply();
            showDisplay();
        });
        choices.requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (!displayVisible) return super.dispatchKeyEvent(event);
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_MENU) {
            if (down && event.getRepeatCount() == 0) openSettingsFromDisplay();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && event.getRepeatCount() == 0) {
                boolean wasVisible = displayControls != null && displayControls.isShown();
                revealGear();
                if (code == KeyEvent.KEYCODE_DPAD_LEFT && playerSwitchButton != null)
                    playerSwitchButton.requestFocusFromTouch();
                else if (gearButton != null && (!wasVisible || code == KeyEvent.KEYCODE_DPAD_RIGHT
                        || (!gearButton.hasFocus() && !playerSwitchButton.hasFocus())))
                    gearButton.requestFocusFromTouch();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_BUTTON_A) {
            if (down && event.getRepeatCount() == 0) {
                if (displayControls != null && displayControls.getVisibility() == View.VISIBLE) {
                    if (playerSwitchButton.hasFocus()) showPlayerPicker();
                    else openSettingsFromDisplay();
                } else {
                    revealGear();
                    if (gearButton != null) gearButton.requestFocusFromTouch();
                }
            }
            return true;
        }
        // Prevent keyboard/media keys from reaching the view-only WebView.
        if (code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_HOME
                && code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN
                && code != KeyEvent.KEYCODE_VOLUME_MUTE && code != KeyEvent.KEYCODE_POWER)
            return true;
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        boolean handled = super.dispatchTouchEvent(event);
        if (displayVisible && event.getActionMasked() == MotionEvent.ACTION_DOWN) revealGear();
        return handled;
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (displayVisible && (event.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE
                || event.getActionMasked() == MotionEvent.ACTION_MOVE))
            revealGear();
        return super.dispatchGenericMotionEvent(event);
    }

    @Override public void onBackPressed() {
        if (displayVisible) finish();
        else if (configured()) returnToNowPlaying();
        else finish();
    }

    private void destroyBrowser() {
        navigationTrace = null;
        optionsEvaluationPending = false;
        optionsEvaluationSerial++;
        invalidateVisualReady();
        WebView old = browser;
        browser = null;
        browserReady = false;
        browserServer = null;
        appliedOptionsScript = null;
        displayRoot = null;
        displayLoading = null;
        hideDisplayControls();
        displayControls = null;
        gearButton = null;
        playerSwitchButton = null;
        if (old == null) return;
        old.stopLoading();
        old.setWebViewClient(null);
        if (old.getParent() instanceof ViewGroup)
            ((ViewGroup) old.getParent()).removeView(old);
        old.destroy();
    }

    Button button(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(16);
        button.setAllCaps(false);
        button.setMinHeight(dp(52));
        button.setPadding(dp(18), dp(10), dp(18), dp(10));
        button.setBackground(buttonBackground());
        int onAccent = contrastingText(ACCENT);
        button.setTextColor(new ColorStateList(
                new int[][]{
                    new int[]{-android.R.attr.state_enabled},
                    new int[]{android.R.attr.state_pressed},
                    new int[]{android.R.attr.state_focused},
                    new int[]{}
                },
                new int[]{blend(BG, TEXT, 0.45f), onAccent, onAccent, TEXT}));
        return button;
    }

    TextView settingsDialogTitle(String value, String tag) {
        TextView title = label(value, 28, settingsTextColor(), true);
        title.setTag(tag);
        title.setPadding(dp(28), dp(22), dp(28), dp(8));
        title.setBackgroundColor(settingsBackgroundColor());
        return title;
    }

    void styleSettingsDialogButton(Button control) {
        Button styled = button(control.getText().toString());
        control.setAllCaps(false);
        control.setTextSize(16);
        control.setTextColor(styled.getTextColors());
        control.setBackground(styled.getBackground());
    }

    void showSettingsDialog(AlertDialog dialog) {
        dialog.show();
        if (dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(settingsBackgroundColor()));
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) {
            message.setTextColor(settingsTextColor());
            message.setTextSize(16);
        }
        ListView choices = dialog.getListView();
        if (choices != null) choices.setBackgroundColor(settingsBackgroundColor());
        int spacing = dp(4);
        for (int which : new int[]{AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL,
                AlertDialog.BUTTON_POSITIVE}) {
            Button control = dialog.getButton(which);
            if (control == null) continue;
            styleSettingsDialogButton(control);
            if (control.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) control.getLayoutParams();
                params.setMarginStart(params.getMarginStart() + spacing);
                params.setMarginEnd(params.getMarginEnd() + spacing);
                params.topMargin += spacing;
                params.bottomMargin += spacing;
                control.setLayoutParams(params);
            }
        }
    }

    private void resolveThemePalette() {
        boolean darkSystem = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        String theme = prefs.getString(KEY_THEME, MaterialTheme.DEFAULT_THEME);
        String color = prefs.getString(KEY_COLOR, MaterialTheme.DEFAULT_COLOR);
        int mode = prefs.getInt(KEY_COLOR_USAGE, MaterialTheme.COLOR_COVER);
        String active = MaterialTheme.effectiveTheme(theme, darkSystem);
        boolean light = "light".equals(active) || active.contains("/light/");
        // Use a matching framework theme for native spinners, popup menus and
        // dialogs even when the Material Skin choice differs from system mode.
        setTheme(light ? android.R.style.Theme_Material_Light_NoActionBar
                : android.R.style.Theme_Material_NoActionBar);
        MaterialTheme.Palette palette = MaterialTheme.palette(theme, color, mode, darkSystem);
        BG = palette.background;
        TEXT = palette.text;
        SUBTEXT = palette.secondary;
        ACCENT = palette.accent;
        String signature = theme + "|" + color + "|" + mode;
        if (signature.equals(prefs.getString(KEY_SAMPLED_PROFILE, ""))) {
            BG = prefs.getInt(KEY_SAMPLED_BG, BG);
            TEXT = prefs.getInt(KEY_SAMPLED_TEXT, TEXT);
            ACCENT = prefs.getInt(KEY_SAMPLED_ACCENT, ACCENT);
        }
    }

    /** Read actual Material Skin computed colors, including custom themes and cover colors. */
    private void sampleWebPalette(WebView view, Runnable completion) {
        if (view == null) { if (completion != null) completion.run(); return; }
        String javascript = "(function(){try{" +
                "var root=getComputedStyle(document.documentElement);" +
                "var app=document.querySelector('.lms-app')||document.body;" +
                "var bg=root.getPropertyValue('--std-background-color').trim();" +
                "var accent=root.getPropertyValue('--accent-color').trim();" +
                "var text=getComputedStyle(app).color;" +
                "return [bg,text,accent].join('|');" +
                "}catch(e){return '';}})()";
        view.evaluateJavascript(javascript, raw -> {
            try {
                String value = new JSONArray("[" + raw + "]").getString(0);
                String[] parts = value.split("\\|", -1);
                if (parts.length == 3 && !parts[0].isEmpty()) {
                    int sampledBg = cssColor(parts[0], BG);
                    int sampledText = cssColor(parts[1], TEXT);
                    int sampledAccent = cssColor(parts[2], ACCENT);
                    String signature = prefs.getString(KEY_THEME, MaterialTheme.DEFAULT_THEME)
                            + "|" + prefs.getString(KEY_COLOR, MaterialTheme.DEFAULT_COLOR)
                            + "|" + prefs.getInt(KEY_COLOR_USAGE, MaterialTheme.COLOR_COVER);
                    prefs.edit().putString(KEY_SAMPLED_PROFILE, signature)
                            .putInt(KEY_SAMPLED_BG, sampledBg)
                            .putInt(KEY_SAMPLED_TEXT, sampledText)
                            .putInt(KEY_SAMPLED_ACCENT, sampledAccent).apply();
                }
            } catch (Exception ignored) { /* Never block settings if JavaScript fails. */ }
            if (completion != null) completion.run();
        });
    }

    /** CSS computed colors can be #RRGGBB, rgb(...) or rgba(...). */
    private int cssColor(String css, int fallback) {
        String value = css.trim();
        if (value.startsWith("#")) return MaterialTheme.parseHex(value, fallback);
        if (value.startsWith("rgb(") || value.startsWith("rgba(")) {
            try {
                String[] channels = value.substring(value.indexOf('(')+1, value.indexOf(')')).split(",");
                if (channels.length >= 3) return Color.rgb(
                        Integer.parseInt(channels[0].trim()),
                        Integer.parseInt(channels[1].trim()),
                        Integer.parseInt(channels[2].trim()));
            } catch (RuntimeException ignored) { }
        }
        return fallback;
    }

    private void openSettingsFromDisplay() {
        WebView current = browser;
        if (!displayVisible || current == null) { showSettings(null); return; }
        sampleWebPalette(current, () -> {
            if (browser == current && displayVisible) showSettings(null);
        });
    }

    /** High-contrast, clearly focused buttons, including on Fire TV's D-pad. */
    private StateListDrawable buttonBackground() {
        StateListDrawable background = new StateListDrawable();
        int onAccent = contrastingText(ACCENT);
        background.addState(new int[]{-android.R.attr.state_enabled},
                buttonShape(blend(BG, TEXT, 0.04f), blend(BG, TEXT, 0.12f), 1));
        background.addState(new int[]{android.R.attr.state_pressed},
                buttonShape(ACCENT, onAccent, 3));
        background.addState(new int[]{android.R.attr.state_focused},
                buttonShape(ACCENT, onAccent, 3));
        background.addState(new int[]{},
                buttonShape(blend(BG, ACCENT, 0.12f), blend(BG, ACCENT, 0.5f), 1));
        return background;
    }

    /** Outline focused text fields and spinners without replacing native controls. */
    FrameLayout framedControl(View control) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(focusBackground());
        frame.setPadding(dp(8), dp(3), dp(8), dp(3));
        frame.addView(control, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        control.setOnFocusChangeListener((view, focused) -> frame.setActivated(focused));
        return frame;
    }

    StateListDrawable focusBackground() {
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_activated},
                buttonShape(blend(BG, ACCENT, 0.14f), ACCENT, 3));
        background.addState(new int[]{android.R.attr.state_focused},
                buttonShape(blend(BG, ACCENT, 0.14f), ACCENT, 3));
        background.addState(new int[]{},
                buttonShape(BG, blend(BG, ACCENT, 0.22f), 1));
        return background;
    }

    private GradientDrawable buttonShape(int fill, int border, int strokeDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(12));
        shape.setStroke(dp(strokeDp), border);
        return shape;
    }

    private static int blend(int from, int to, float amount) {
        return Color.rgb(
                Math.round(Color.red(from) * (1 - amount) + Color.red(to) * amount),
                Math.round(Color.green(from) * (1 - amount) + Color.green(to) * amount),
                Math.round(Color.blue(from) * (1 - amount) + Color.blue(to) * amount));
    }

    /** WCAG luminance threshold: choose readable text for any wallpaper accent. */
    private static int contrastingText(int background) {
        double brightness = 0.2126 * linear(Color.red(background))
                + 0.7152 * linear(Color.green(background))
                + 0.0722 * linear(Color.blue(background));
        return brightness > 0.179 ? Color.BLACK : Color.WHITE;
    }

    private static double linear(int component) {
        double value = component / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    /** Display the installed APK version, not the Android-internal versionCode. */
    private String installedVersionLabel() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return "Version " + (TextUtils.isEmpty(version) ? "unknown" : version);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "Version unknown";
        }
    }

    TextView label(String value, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    int settingsBackgroundColor() { return BG; }
    int settingsTextColor() { return TEXT; }
    int settingsSecondaryColor() { return SUBTEXT; }
    int settingsAccentColor() { return ACCENT; }

    void styleSettingsCheckbox(CheckBox checkbox) {
        checkbox.setTextColor(TEXT);
        checkbox.setTextSize(17);
        checkbox.setButtonTintList(ColorStateList.valueOf(ACCENT));
        checkbox.setBackground(focusBackground());
        checkbox.setPadding(dp(10), dp(8), dp(10), dp(8));
    }

    private CheckBox displayCheckbox(String text, boolean checked, String preferenceKey) {
        CheckBox checkbox = new CheckBox(this);
        checkbox.setText(text);
        checkbox.setTag("settings:" + preferenceKey);
        checkbox.setTextColor(TEXT);
        checkbox.setTextSize(17);
        checkbox.setButtonTintList(ColorStateList.valueOf(ACCENT));
        checkbox.setBackground(focusBackground());
        checkbox.setPadding(dp(10), dp(8), dp(10), dp(8));
        checkbox.setChecked(checked);
        checkbox.setOnCheckedChangeListener((button, value) ->
                prefs.edit().putBoolean(preferenceKey, value).apply());
        return checkbox;
    }

    private EditText input(String value, String hint) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(value);
        input.setHint(hint);
        input.setTextColor(TEXT);
        input.setHintTextColor(SUBTEXT);
        input.setTextSize(18);
        input.setSelectAllOnFocus(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        return input;
    }

    private void add(LinearLayout parent, View child, int top, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(top);
        params.bottomMargin = dp(bottom);
        parent.addView(child, params);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
