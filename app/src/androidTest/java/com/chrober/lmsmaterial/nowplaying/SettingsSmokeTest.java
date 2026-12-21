package com.chrober.lmsmaterial.nowplaying;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import android.view.View;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import android.widget.TextView;

/** API 22+ native UI tests, running on a clean emulator profile. */
@RunWith(AndroidJUnit4.class)
public final class SettingsSmokeTest {
    @Before public void clearConfiguration() {
        ApplicationProvider.getApplicationContext()
                .getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    private static View findText(View root, String text) {
        if (root instanceof TextView && text.contentEquals(((TextView) root).getText()))
            return root;
        if (root instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) root;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View match = findText(parent.getChildAt(i), text);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static EditText findInput(View root) {
        if (root instanceof EditText) return (EditText) root;
        if (root instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) root;
            for (int i = 0; i < parent.getChildCount(); i++) {
                EditText match = findInput(parent.getChildAt(i));
                if (match != null) return match;
            }
        }
        return null;
    }

    @Test public void splashUsesNativeAndroidBackgroundInLightAndDarkMode() {
        checkSplashColors(Configuration.UI_MODE_NIGHT_NO);
        checkSplashColors(Configuration.UI_MODE_NIGHT_YES);
    }

    private void checkSplashColors(int nightMode) {
        Context app = ApplicationProvider.getApplicationContext();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightMode;
        Context configured = app.createConfigurationContext(config);
        Resources.Theme theme = configured.getResources().newTheme();
        theme.applyStyle(R.style.AppTheme, true);

        TypedArray background = theme.obtainStyledAttributes(
                new int[]{android.R.attr.colorBackground,
                        android.R.attr.windowBackground});
        final int expectedColor;
        try {
            expectedColor = background.getColor(0, 0);
            if (Build.VERSION.SDK_INT >= 31) {
                assertEquals("Android 12+ window background should match system theme",
                        expectedColor, background.getColor(1, 0));
            } else {
                assertEquals("Legacy splash should use the Lyrion icon drawable",
                        R.drawable.startup_background, background.getResourceId(1, 0));
            }
        } finally {
            background.recycle();
        }

        if (Build.VERSION.SDK_INT >= 31) {
            TypedArray splash = theme.obtainStyledAttributes(
                    new int[]{android.R.attr.windowSplashScreenBackground});
            try {
                assertEquals("System splash should use Android theme background",
                        expectedColor, splash.getColor(0, 0));
            } finally {
                splash.recycle();
            }
            return;
        }

        TypedArray preview = theme.obtainStyledAttributes(
                new int[]{android.R.attr.windowDisablePreview});
        try {
            assertFalse("Keep Android's native splash preview",
                    preview.getBoolean(0, false));
        } finally {
            preview.recycle();
        }

        Drawable drawable = configured.getResources()
                .getDrawable(R.drawable.startup_background, theme);
        assertTrue("Splash should combine the themed background and existing logo",
                drawable instanceof LayerDrawable);
        LayerDrawable layers = (LayerDrawable) drawable;
        assertEquals(2, layers.getNumberOfLayers());

        Drawable fill = layers.getDrawable(0);
        assertTrue("Background should be theme-resolved solid fill",
                fill instanceof GradientDrawable);
        // GradientDrawable.getColor() is unavailable on the supported API 22.
        // Rendering the solid shape verifies the actual resolved system color
        // on every supported Android version instead.
        Bitmap sample = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        try {
            fill.setBounds(0, 0, 8, 8);
            fill.draw(new Canvas(sample));
            assertEquals("Splash background must follow Android's Light/Dark theme",
                    expectedColor, sample.getPixel(4, 4));
        } finally {
            sample.recycle();
        }

        Drawable logo = layers.getDrawable(1);
        assertTrue("Logo should be the existing BitmapDrawable",
                logo instanceof BitmapDrawable);
        assertEquals("Logo should remain centered", Gravity.CENTER,
                ((BitmapDrawable) logo).getGravity());
    }

    @Test public void removedPerformanceExperimentsAreNeitherShownNorPersisted() {
        ApplicationProvider.getApplicationContext()
                .getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                .edit().putBoolean("experimental_offscreen_preraster", true)
                .putBoolean("experimental_early_now_playing", true).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                assertNull(findText(root, "PERFORMANCE (EXPERIMENTAL)"));
                assertNull(findText(root, "Pre-render hidden WebView"));
                assertNull(findText(root, "Early Now Playing readiness"));
                android.content.SharedPreferences settings = activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE);
                assertFalse(settings.contains("experimental_offscreen_preraster"));
                assertFalse(settings.contains("experimental_early_now_playing"));
            });
        }
    }

    @Test public void firstLaunchShowsNativeSettingsAndSetupActions() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                assertNotNull(findText(root, "Lyrion Display"));
                assertNotNull(findText(root, "LYRION SERVER"));
                assertNotNull(findText(root, "PLAYER"));
                Button start = (Button) findText(root, "Start Now Playing");
                assertNotNull(start);
                assertFalse(start.isEnabled());
                assertNull(findText(root, "Save and show Now Playing"));
                assertNull(findText(root, "Cancel and return to Now Playing"));
                assertNotNull(findText(root, "Show date and time"));
                assertNotNull(findText(root, "Show player name"));
                assertNotNull(findText(root, "Show track number"));
                assertNotNull(findText(root, "Show background image"));
                assertNotNull(findText(root, "Show artist context"));
                assertNull(findText(root, "Playlist position shows the current track's place in the playback queue (for example, 7 / 42)."));
                String version;
                try {
                    version = activity.getPackageManager().getPackageInfo(
                            activity.getPackageName(), 0).versionName;
                } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                    throw new AssertionError("Installed package metadata missing", e);
                }
                TextView footer = (TextView) findText(root, "Version " + version);
                assertNotNull("Installed version should appear as Settings footer", footer);
                assertFalse("Version footer must not take TV remote focus", footer.isFocusable());
                assertNotNull(findInput(root));
            });
        }
    }

    @Test public void invalidServerCannotBeSaved() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                EditText input = findInput(root);
                Button start = (Button) findText(root, "Start Now Playing");
                assertNotNull(input);
                assertNotNull(start);
                input.setText("ftp://not-a-lyrion-server");
                assertFalse(start.isEnabled());
                String configured = activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE).getString("server", "");
                assertEquals("", configured);
            });
        }
    }

    @Test public void settingsScrollPositionSurvivesNavigationWithinActivity() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicInteger saved = new AtomicInteger();
            scenario.onActivity(activity -> {
                ViewGroup root = activity.findViewById(android.R.id.content);
                ScrollView scroll = (ScrollView) root.getChildAt(0);
                assertTrue("Settings must have scrollable content", scroll.getChildAt(0).getHeight() > scroll.getHeight());
                int y = (scroll.getChildAt(0).getHeight() - scroll.getHeight()) / 2;
                scroll.scrollTo(0, y);
                saved.set(scroll.getScrollY());
                assertTrue(saved.get() > 0);
                // Supply a local, unreachable endpoint. Enter the real display
                // path and reopen Settings immediately, before asynchronous
                // preflight can finish; no external LMS is required.
                activity.getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                        .edit().putString("server", "http://127.0.0.1:1")
                        .putString("player_id", "test-player").commit();
                try {
                    Method display = MainActivity.class.getDeclaredMethod("showDisplay");
                    Method settings = MainActivity.class.getDeclaredMethod("showSettings", String.class);
                    display.setAccessible(true);
                    settings.setAccessible(true);
                    display.invoke(activity);
                    settings.invoke(activity, (String) null);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("Could not exercise Settings navigation", e);
                }
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> {
                ViewGroup root = activity.findViewById(android.R.id.content);
                ScrollView scroll = (ScrollView) root.getChildAt(0);
                assertEquals("Reopening Settings restores the previous scroll offset",
                        saved.get(), scroll.getScrollY());
                android.content.SharedPreferences prefs = activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE);
                assertFalse("Navigation state is not a persistent preference", prefs.contains("settings_scroll_y"));
                prefs.edit().clear().commit();
            });
        }
    }

    @Test public void disablingAnimationsHidesAllTransitionSettings() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                android.widget.CheckBox animate = root.findViewWithTag("settings:animate_track_changes");
                android.widget.CheckBox background = root.findViewWithTag("settings:show_background_image");
                android.widget.Spinner coverMode = root.findViewWithTag("settings:cover_transition");
                android.widget.Spinner bgMode = root.findViewWithTag("settings:background_transition");
                android.widget.Spinner textMode = root.findViewWithTag("settings:track_text_transition");
                android.widget.Spinner duration = root.findViewWithTag("settings:transition_duration");
                assertTrue(animate.isChecked());
                assertTrue(background.isChecked());
                assertSame(background.getParent(), animate.getParent());
                ViewGroup appearance = (ViewGroup) background.getParent();
                assertTrue("Background toggle precedes animation toggle",
                        appearance.indexOfChild(background) < appearance.indexOfChild(animate));
                assertTrue(bgMode.isShown());
                assertTrue(bgMode.isEnabled());
                assertTrue(textMode.isShown());
                assertTrue(duration.isShown());
                assertTrue(coverMode.isShown());
                assertEquals("Crossfade", coverMode.getSelectedItem());
                assertEquals(9, coverMode.getCount());
                assertEquals(bgMode.getCount(), coverMode.getCount());
                assertEquals(textMode.getCount(), coverMode.getCount());
                for (int i = 0; i < coverMode.getCount(); i++) {
                    assertEquals(coverMode.getItemAtPosition(i), bgMode.getItemAtPosition(i));
                    assertEquals(coverMode.getItemAtPosition(i), textMode.getItemAtPosition(i));
                }
                assertEquals("Blur & crossfade", coverMode.getItemAtPosition(7));
                coverMode.setSelection(7);
                int coverSelection = coverMode.getSelectedItemPosition();
                int bgSelection = bgMode.getSelectedItemPosition();
                int textSelection = textMode.getSelectedItemPosition();
                int durationSelection = duration.getSelectedItemPosition();
                animate.performClick();
                assertFalse(coverMode.isShown());
                assertFalse(bgMode.isShown());
                assertFalse(textMode.isShown());
                assertFalse(duration.isShown());
                assertFalse(findText(root, "Cover transition").isShown());
                assertFalse(findText(root, "Background transition").isShown());
                assertFalse(findText(root, "Track text transition").isShown());
                assertFalse(findText(root, "Transition duration").isShown());
                assertTrue(background.isShown());
                assertTrue(background.isChecked());
                background.performClick();
                assertFalse(coverMode.isShown());
                assertFalse(bgMode.isShown());
                assertFalse(textMode.isShown());
                assertFalse(duration.isShown());
                animate.performClick();
                assertFalse(bgMode.isShown());
                assertFalse(findText(root, "Background transition").isShown());
                assertTrue(coverMode.isShown());
                assertTrue(textMode.isShown());
                assertTrue(duration.isShown());
                background.performClick();
                assertTrue(bgMode.isShown());
                assertTrue(bgMode.isEnabled());
                assertEquals(1f, ((View) bgMode.getParent().getParent()).getAlpha(), 0f);
                background.performClick();
                assertFalse(bgMode.isShown());
                assertTrue(coverMode.isShown());
                assertTrue(textMode.isShown());
                assertTrue(duration.isShown());
                background.performClick();
                assertTrue(bgMode.isShown());
                assertTrue(bgMode.isEnabled());
                assertEquals(coverSelection, coverMode.getSelectedItemPosition());
                assertEquals(bgSelection, bgMode.getSelectedItemPosition());
                assertEquals(textSelection, textMode.getSelectedItemPosition());
                assertEquals(durationSelection, duration.getSelectedItemPosition());
            });
        }
    }

    @Test public void obsoleteResolutionPreferenceIsRemovedOnUpgrade() {
        ApplicationProvider.getApplicationContext()
                .getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                .edit().putString("display_resolution", "1920x1080").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                assertNull(root.findViewWithTag("settings:display_resolution"));
                assertNull(findText(root, "Display resolution"));
                assertFalse(activity.getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                        .contains("display_resolution"));
            });
        }
    }

    @Test public void settingsDoNotKeepDisplayAwake() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                int flags = activity.getWindow().getAttributes().flags;
                assertEquals(0, flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }
    }


    @Test public void perPlayerColorExplainsWhereTheColorIsConfigured() {
        ApplicationProvider.getApplicationContext()
                .getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                .edit().putInt("material_color_usage", MaterialTheme.COLOR_PLAYER).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                assertNotNull(findText(root,
                        "Uses the color assigned to this player in Material Skin's player settings."));
                assertNull(findText(root, "Accent follows Material Skin's current player."));
                assertNull(findText(root, "Accent follows Material Skin's current album cover."));
                assertNull(findText(root, "Accent color"));
            });
        }
    }

    @Test public void settingsGroupAppearanceAndNowPlayingOptionsInLogicalOrder() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                String[] expected = {
                        "APPEARANCE", "Theme", "Color", "Display font", "Show background image",
                        "DISPLAY", "Keep screen awake", "NOW PLAYING CONTENT",
                        "Show track number", "Show artist context",
                        "Show technical track information", "Show playback progress",
                        "Show playlist position", "Show player name", "Show date and time"
                };
                View appearance = findText(root, expected[0]);
                assertNotNull(appearance);
                ViewGroup content = (ViewGroup) appearance.getParent();
                int previous = -1;
                for (String text : expected) {
                    View item = findText(root, text);
                    assertNotNull(text, item);
                    assertSame(text, content, item.getParent());
                    int position = content.indexOfChild(item);
                    assertTrue("Unexpected order: " + text, position > previous);
                    previous = position;
                }
            });
        }
    }

    @Test public void nativeTrackOptionsDefaultAndPersistIndependently() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                android.widget.CheckBox track = (android.widget.CheckBox) findText(root, "Show track number");
                android.widget.CheckBox background = (android.widget.CheckBox) findText(root, "Show background image");
                android.widget.CheckBox context = (android.widget.CheckBox) findText(root, "Show artist context");
                assertNotNull(track);
                assertNotNull(background);
                assertNotNull(context);
                assertFalse(track.isChecked());
                assertTrue(background.isChecked());
                assertTrue(context.isChecked());
                track.performClick();
                assertTrue(background.isChecked());
                assertTrue(context.isChecked());
                background.performClick();
                assertTrue(track.isChecked());
                assertTrue(context.isChecked());
                context.performClick();
                android.content.SharedPreferences prefs = activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE);
                assertTrue(prefs.getBoolean("show_track_number", false));
                assertFalse(prefs.getBoolean("show_background_image", true));
                assertFalse(prefs.getBoolean("show_artist_context", true));
                assertTrue(prefs.getBoolean("show_queue_position", true));
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                android.widget.CheckBox track = (android.widget.CheckBox) findText(root, "Show track number");
                android.widget.CheckBox background = (android.widget.CheckBox) findText(root, "Show background image");
                android.widget.CheckBox context = (android.widget.CheckBox) findText(root, "Show artist context");
                assertTrue(track.isChecked());
                assertFalse(background.isChecked());
                assertFalse(context.isChecked());
                track.performClick();
                background.performClick();
                context.performClick();
                android.content.SharedPreferences prefs = activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE);
                assertFalse(prefs.getBoolean("show_track_number", true));
                assertTrue(prefs.getBoolean("show_background_image", false));
                assertTrue(prefs.getBoolean("show_artist_context", false));
            });
        }
    }

    @Test public void contentOptionsSaveImmediatelyWithoutSavingButton() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                android.widget.CheckBox technical = (android.widget.CheckBox)
                        findText(root, "Show technical track information");
                android.widget.CheckBox clock = (android.widget.CheckBox)
                        findText(root, "Show date and time");
                android.widget.CheckBox playerName = (android.widget.CheckBox)
                        findText(root, "Show player name");
                assertNotNull(technical);
                assertNotNull(clock);
                assertNotNull(playerName);
                assertFalse(technical.isChecked());
                assertFalse(clock.isChecked());
                assertFalse(playerName.isChecked());
                playerName.performClick();
                android.content.SharedPreferences independent = activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE);
                assertTrue(independent.getBoolean("show_player_name", false));
                assertFalse(independent.getBoolean("show_material_clock", false));
                technical.performClick();
                clock.performClick();
                android.content.SharedPreferences prefs = activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE);
                assertTrue(prefs.getBoolean("show_technical_info", false));
                assertTrue(prefs.getBoolean("show_material_clock", false));
                assertTrue(prefs.getBoolean("show_player_name", false));
                assertEquals("", prefs.getString("server", ""));
            });
            // Saving on change survives a settings recreation without pressing Back.
            scenario.recreate();
            scenario.onActivity(activity -> {
                View root = activity.findViewById(android.R.id.content);
                assertTrue(((android.widget.CheckBox) findText(
                        root, "Show technical track information")).isChecked());
                assertTrue(((android.widget.CheckBox) findText(
                        root, "Show date and time")).isChecked());
                android.widget.CheckBox playerName = (android.widget.CheckBox) findText(root, "Show player name");
                assertTrue(playerName.isChecked());
                playerName.performClick();
                assertFalse(activity.getSharedPreferences("material_now_playing", Context.MODE_PRIVATE)
                        .getBoolean("show_player_name", true));
                assertTrue(((android.widget.CheckBox) findText(root, "Show date and time")).isChecked());
            });
        }
    }
    @Test public void bundledFontSelectionSurvivesRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                android.widget.Spinner font = activity.findViewById(android.R.id.content)
                        .findViewWithTag("settings:display_font");
                assertNotNull(font);
                assertEquals(14, font.getCount());
                assertEquals("Default (Material Skin)", font.getSelectedItem());
                View manage=activity.findViewById(android.R.id.content)
                        .findViewWithTag("settings:manage_online_fonts");
                assertTrue(manage instanceof Button);
                assertEquals("Manage online fonts…",((Button)manage).getText().toString());
                for (int i=1;i<DisplayFonts.LABELS.length;i++)
                    assertEquals(DisplayFonts.LABELS[i], font.getItemAtPosition(i));
                font.setSelection(DisplayFonts.index("instrument-serif"));
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.recreate();
            scenario.onActivity(activity -> {
                android.widget.Spinner font = activity.findViewById(android.R.id.content)
                        .findViewWithTag("settings:display_font");
                assertEquals("Instrument Serif", font.getSelectedItem());
                assertEquals("instrument-serif", activity.getSharedPreferences(
                        "material_now_playing", Context.MODE_PRIVATE).getString("display_font", ""));
                font.setSelection(0);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> assertEquals("default", activity.getSharedPreferences(
                    "material_now_playing", Context.MODE_PRIVATE).getString("display_font", "")));
        }
    }

    @Test public void bundledFontsAreServedOnlyFromTheTrustedOriginAndCatalog() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                String origin = "http://127.0.0.1:9000";
                for (int i = 1; i < DisplayFonts.KEYS.length; i++) {
                    String path = DisplayFonts.REQUEST_PREFIX + DisplayFonts.KEYS[i] + "/regular.ttf";
                    android.webkit.WebResourceResponse response = activity.bundledFontResponse(origin, origin + path);
                    assertNotNull(path, response);
                    assertEquals(path, "font/ttf", response.getMimeType());
                    try (java.io.InputStream data = response.getData()) {
                        assertEquals(0, data.read());
                        assertEquals(1, data.read());
                        assertEquals(0, data.read());
                        assertEquals(0, data.read());
                    } catch (java.io.IOException e) {
                        throw new AssertionError(path, e);
                    }
                    assertNull(activity.bundledFontResponse(origin, "https://example.org" + path));
                    assertNull(activity.bundledFontResponse(origin, origin + path + "?other=1"));
                }
                assertNull(activity.bundledFontResponse(origin, origin + DisplayFonts.REQUEST_PREFIX + "../other"));
                assertNull(activity.bundledFontResponse(origin, origin + DisplayFonts.REQUEST_PREFIX + "arya/OFL.txt"));
            });
        }
    }

    @Test public void downloadedFontGroupIsSeparatedAndSelectionUsesStableKey() throws Exception {
        Context context=ApplicationProvider.getApplicationContext();
        java.io.File root=new java.io.File(context.getFilesDir(),"downloaded-fonts");
        String[] ids={"test-font-z","test-font-a"};
        String[] families={"ZZ Test Font","AA Test Font"};
        DownloadedFontStore store=new DownloadedFontStore(context.getFilesDir());
        try {
            for(int i=0;i<ids.length;i++){
                java.io.File dir=new java.io.File(root,ids[i]);
                assertTrue(dir.mkdirs()||dir.isDirectory());
                for(String name:new String[]{"0.woff","0.woff2","LICENSE"})
                    try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,name))){
                        out.write(new byte[]{1,2,3});
                    }
                org.json.JSONObject face=new org.json.JSONObject().put("weight",400)
                        .put("range","U+0000-00FF").put("woff","0.woff").put("woff2","0.woff2");
                org.json.JSONObject font=new org.json.JSONObject().put("id",ids[i])
                        .put("family",families[i]).put("version","5.0.0")
                        .put("faces",new org.json.JSONArray().put(face));
                try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,"font.json"))){
                    out.write(font.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(activity->{
                    android.widget.Spinner font=activity.findViewById(android.R.id.content)
                            .findViewWithTag("settings:display_font");
                    int builtIn=DisplayFonts.KEYS.length;
                    assertEquals(builtIn+3,font.getCount());
                    assertEquals("Default (Material Skin)",font.getItemAtPosition(0));
                    assertEquals("Downloaded fonts",font.getItemAtPosition(builtIn));
                    android.widget.ListAdapter adapter=(android.widget.ListAdapter)font.getAdapter();
                    assertFalse(adapter.isEnabled(builtIn));
                    assertTrue(adapter.isEnabled(builtIn+1));
                    assertEquals("AA Test Font",font.getItemAtPosition(builtIn+1));
                    assertEquals("ZZ Test Font",font.getItemAtPosition(builtIn+2));
                    font.setSelection(builtIn+2);
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.recreate();
                scenario.onActivity(activity->{
                    android.widget.Spinner font=activity.findViewById(android.R.id.content)
                            .findViewWithTag("settings:display_font");
                    assertEquals("ZZ Test Font",font.getSelectedItem());
                    assertEquals("online:test-font-z",activity.getSharedPreferences(
                            "material_now_playing",Context.MODE_PRIVATE).getString("display_font",""));
                });
            }
        }finally{
            for(String id:ids)store.remove(id);
            context.getSharedPreferences("material_now_playing",Context.MODE_PRIVATE)
                    .edit().remove("display_font").commit();
        }
    }

    @Test public void fontBrowserDpadEscapesAndRestoresSelection() throws Exception {
        Context context=ApplicationProvider.getApplicationContext();
        android.app.Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
        android.content.SharedPreferences prefs=context.getSharedPreferences("online_font_privacy",0);
        android.content.SharedPreferences appPrefs=context.getSharedPreferences("material_now_playing",0);
        boolean hadServer=appPrefs.contains("server"),hadPlayer=appPrefs.contains("player_id");
        boolean hadPreviewText=appPrefs.contains(OnlineFontBrowser.PREVIEW_TEXT_KEY);
        String previousPreviewText=appPrefs.getString(OnlineFontBrowser.PREVIEW_TEXT_KEY,null);
        String previousServer=appPrefs.getString("server",null),previousPlayer=appPrefs.getString("player_id",null);
        java.io.File cacheFile=new java.io.File(context.getFilesDir(),"fontsource-catalogue.json");
        // Fresh local catalogue and disabled previews: no real provider requests.
        byte[] previous=null;
        if(cacheFile.exists())try(java.io.FileInputStream in=new java.io.FileInputStream(cacheFile)){
            previous=FontsourceClient.read(in,FontsourceClient.MAX_JSON+4096);
        }
        java.io.File dir=java.io.File.createTempFile("navigation-fonts-","",context.getCacheDir());
        assertTrue(dir.delete());assertTrue(dir.mkdir());
        DownloadedFontStore store=new DownloadedFontStore(dir);
        try{
            prefs.edit().clear().commit();
            // Avoid automatic discovery opening a separate asynchronous dialog
            // on top of the keyboard during this interaction test.
            appPrefs.edit().putString("server","127.0.0.1:1").remove("player_id")
                    .remove(OnlineFontBrowser.PREVIEW_TEXT_KEY).commit();
            FontsourceConsent consent=new FontsourceConsent(context);
            consent.setEnabled(true);
            org.json.JSONArray fonts=new org.json.JSONArray();
            byte[] localWoff=OnlineFontStorageTest.fixtureWoff();
            byte[] cachedTtf;
            try(java.io.InputStream in=context.getAssets().open("fonts/arya/regular.ttf")){
                cachedTtf=FontsourceClient.read(in,FontPreviewCache.MAX_PREVIEW_BYTES);
            }
            String cachedUrl="https://cdn.jsdelivr.net/fontsource/fonts/navigation-font-10@5.0.0/latin-400-normal.ttf";
            DownloadedFontStore.Face cachedFace=new DownloadedFontStore.Face(400,"latin","U+0000-00FF","","",cachedUrl);
            new FontPreviewCache(context.getCacheDir()).get(new DownloadedFontStore.Plan("navigation-font-10","Navigation Font 10","5.0.0",
                    java.util.Collections.singletonList(cachedFace)),(u,t,l)->new FontsourceClient.Response(200,null,cachedTtf));
            for(int i=0;i<80;i++){
                String id=String.format(java.util.Locale.ROOT,"navigation-font-%02d",i);
                String family=String.format(java.util.Locale.ROOT,"Navigation Font %02d",i);
                fonts.put(new org.json.JSONObject().put("id",id).put("family",family)
                        .put("type","google").put("category",i<40?"serif":"display"));
                if(i<3){
                    java.io.File fontDir=new java.io.File(new java.io.File(dir,"downloaded-fonts"),id);
                    assertTrue(fontDir.mkdirs());
                    for(String name:new String[]{"0.woff","0.woff2","LICENSE"})
                        try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(fontDir,name))){
                            out.write(name.equals("0.woff")?localWoff:new byte[]{1,2,3});
                        }
                    org.json.JSONObject face=new org.json.JSONObject().put("weight",400)
                            .put("range","U+0000-00FF").put("woff","0.woff").put("woff2","0.woff2");
                    org.json.JSONObject font=new org.json.JSONObject().put("id",id)
                            .put("family",family).put("version","5.0.0")
                            .put("faces",new org.json.JSONArray().put(face));
                    try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(fontDir,"font.json"))){
                        out.write(font.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                }
            }
            // Bundled fonts also appear upstream but must not be offered twice.
            fonts.put(new org.json.JSONObject().put("id","arya").put("family","Arya")
                    .put("type","google").put("category","serif"));
            new FontCatalogueCache(context.getFilesDir()).refresh((u,t,l)->
                    new FontsourceClient.Response(200,"navigation-test",
                            fonts.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    true,System.currentTimeMillis());
            instrumentation.setInTouchMode(false);
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                OnlineFontBrowser[] browser=new OnlineFontBrowser[1];
                scenario.onActivity(activity->{
                    browser[0]=new OnlineFontBrowser(activity,store,new OnlineFontBrowser.SessionOptions(),new OnlineFontBrowser.Listener(){
                        @Override public void removed(java.util.List<String> keys){}
                        @Override public void closed(){}
                    });
                    browser[0].show();
                });
                OnlineFontBrowser b=browser[0];
                android.app.AlertDialog dialog=fontBrowserField(b,"dialog",android.app.AlertDialog.class);
                android.widget.ListView list=fontBrowserField(b,"list",android.widget.ListView.class);
                Button jump=fontBrowserField(b,"jumpTo",Button.class);
                android.widget.Spinner category=fontBrowserField(b,"category",android.widget.Spinner.class);
                TextView count=fontBrowserField(b,"countStatus",TextView.class);
                android.widget.CheckBox installed=fontBrowserField(b,"installedOnly",android.widget.CheckBox.class);
                Button selectAll=fontBrowserField(b,"selectAll",Button.class);
                Button remove=fontBrowserField(b,"removeSelected",Button.class);
                android.widget.CheckBox previews=fontBrowserField(b,"showPreviews",android.widget.CheckBox.class);
                EditText previewText=fontBrowserField(b,"previewText",EditText.class);
                View previewFrame=fontBrowserField(b,"previewTextFrame",View.class);
                String defaultPreview="When the Music's Over \u2022 Strange Days (1967)";
                EditText search=fontBrowserField(b,"search",EditText.class);
                Button clearSearch=dialog.findViewById(search.getNextFocusRightId());
                try{
                    scenario.onActivity(a->{
                        assertEquals("Font search window must permit IME",0,
                                dialog.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                        assertTrue("Search must remain a text editor",search.onCheckIsTextEditor());
                        assertEquals(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH,
                            search.getImeOptions() & android.view.inputmethod.EditorInfo.IME_MASK_ACTION);
                        assertEquals(android.view.inputmethod.EditorInfo.IME_ACTION_DONE,
                            previewText.getImeOptions() & android.view.inputmethod.EditorInfo.IME_MASK_ACTION);
                        assertNotNull(clearSearch);
                        assertFalse(clearSearch.isShown());
                        assertEquals(View.GONE,previewFrame.getVisibility());
                        TextView previewLabel=previewFrame.findViewWithTag("font-preview:label");
                        assertNotNull(previewLabel);
                        assertEquals("Preview Text",previewLabel.getText().toString());
                        assertEquals(previewText.getId(),previewLabel.getLabelFor());
                        assertFalse(previewLabel.isShown());
                        assertEquals(defaultPreview,previewText.getText().toString());
                        assertEquals(a.settingsTextColor(),previews.getCurrentTextColor());
                        assertEquals(a.settingsTextColor(),search.getCurrentTextColor());
                        assertTrue(jump.getBackground() instanceof android.graphics.drawable.StateListDrawable);
                        assertTrue(previews.getBackground() instanceof android.graphics.drawable.StateListDrawable);
                    });
                    boolean[] ready={false};
                    for(int i=0;i<100&&!ready[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->ready[0]=list.getCount()==80&&jump.isEnabled());
                        if(!ready[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Fixture catalogue did not load",ready[0]);
                    scenario.onActivity(a->{
                        assertEquals("80 shown · 81 catalogue · 1 built in",count.getText().toString());
                        assertCompactFontRow(list);
                        category.setSelection(2); // Serif
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals("40 shown · 81 catalogue · 1 built in",count.getText().toString());
                        search.setText("Navigation Font 0");
                        assertEquals("10 shown · 81 catalogue · 1 built in",count.getText().toString());
                        search.setText("No matching family");
                        assertEquals("0 shown · 81 catalogue · 1 built in",count.getText().toString());
                        search.setText("");category.setSelection(0);
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals("80 shown · 81 catalogue · 1 built in",count.getText().toString());
                        assertFalse(installed.isChecked());
                        int height=Math.round(520*a.getResources().getDisplayMetrics().density);
                        dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,height);
                        assertTrue(list.requestFocus());list.setSelection(0);
                    });
                    instrumentation.waitForIdleSync();
                    for(int i=0;i<15;i++){
                        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN);
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            View row=list.getSelectedView();assertNotNull(row);
                            android.graphics.Rect visibleRow=new android.graphics.Rect();
                            assertTrue("Selected row must be visible",row.getGlobalVisibleRect(visibleRow));
                            android.graphics.Rect visibleList=new android.graphics.Rect();
                            list.getGlobalVisibleRect(visibleList);
                            int[] rowXY=new int[2];row.getLocationOnScreen(rowXY);
                            int[] listXY=new int[2];list.getLocationOnScreen(listXY);
                            assertEquals("Selected row must be fully visible: rowY="+rowXY[1]
                                    +" rowRect="+visibleRow+" listY="+listXY[1]
                                    +" listHeight="+list.getHeight()+" listRect="+visibleList,
                                    row.getHeight(),visibleRow.height());
                            // Assert the actual highlighted selector, not only
                            // getSelectedView(): these can diverge on a D-pad key-up.
                            android.graphics.Rect highlight=list.getSelector().getBounds();
                            assertFalse("Selector must have visible bounds",highlight.isEmpty());
                            assertTrue("Selector must be aligned with selected row: "+highlight
                                    +" rowTop="+row.getTop()+" rowBottom="+row.getBottom(),
                                    highlight.centerY()>=row.getTop() && highlight.centerY()<row.getBottom());
                            assertTrue("Selector must be inside list viewport: "+highlight,
                                    highlight.top>=0 && highlight.bottom<=list.getHeight());
                        });
                    }
                    // Also exercise accelerated repeats and release, rather
                    // than treating a long press as many isolated key taps.
                    long down=android.os.SystemClock.uptimeMillis();
                    int[] beforeRepeat={0};
                    scenario.onActivity(a->{
                        beforeRepeat[0]=list.getSelectedItemPosition();
                        dialog.dispatchKeyEvent(new android.view.KeyEvent(down,down,
                                android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_DOWN,0));
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        dialog.dispatchKeyEvent(new android.view.KeyEvent(down,down+1600,
                                android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_DOWN,3));
                        dialog.dispatchKeyEvent(new android.view.KeyEvent(down,down+1650,
                                android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_DPAD_DOWN,0));
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertTrue("Held D-pad must accelerate",list.getSelectedItemPosition()>=beforeRepeat[0]+10);
                        View row=list.getSelectedView();assertNotNull(row);
                        android.graphics.Rect visibleRow=new android.graphics.Rect();
                        assertTrue(row.getGlobalVisibleRect(visibleRow));
                        assertEquals("Selected row stays fully visible after release",row.getHeight(),visibleRow.height());
                        android.graphics.Rect highlight=list.getSelector().getBounds();
                        assertFalse(highlight.isEmpty());
                        assertTrue("Highlight stays on selected row after release",
                                highlight.centerY()>=row.getTop()&&highlight.centerY()<row.getBottom());
                    });
                    scenario.onActivity(a->{
                        dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT);
                        assertTrue(list.requestFocus());
                        list.setSelectionFromTop(35,0);
                    });
                    instrumentation.waitForIdleSync();
                    int[] top={0};
                    scenario.onActivity(a->{
                        assertEquals(35,list.getSelectedItemPosition());
                        assertNotNull(list.getSelectedView());
                        top[0]=list.getSelectedView().getTop();
                        fontBrowserKey(dialog,android.view.KeyEvent.KEYCODE_DPAD_LEFT);
                        assertTrue("Left must focus Jump to directly",jump.hasFocus());
                        assertTrue(list.requestFocus());
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals(35,list.getSelectedItemPosition());
                        assertEquals(top[0],list.getSelectedView().getTop());
                        fontBrowserKey(dialog,android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                        assertTrue("Right must focus category directly",category.hasFocus());
                        assertTrue(list.requestFocus());
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals(35,list.getSelectedItemPosition());
                        assertEquals(top[0],list.getSelectedView().getTop());
                        search.setText("Navigation Font 0");
                        installed.performClick();
                        assertTrue(installed.isChecked());
                        assertEquals("Only installed (3)",installed.getText().toString());
                        assertEquals("Navigation Font 0",search.getText().toString());
                        assertTrue(category.isShown());
                        assertTrue(jump.isShown());
                        assertTrue(jump.isEnabled());
                        assertEquals(3,list.getCount());
                        assertTrue(list.requestFocus());
                        list.setSelection(1);
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        fontBrowserKey(dialog,android.view.KeyEvent.KEYCODE_DPAD_LEFT);
                        assertTrue(jump.hasFocus());
                        assertTrue(list.requestFocus());
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals(1,list.getSelectedItemPosition());
                        assertCompactFontRow(list);
                        assertFalse(remove.isEnabled());
                        fontBrowserKey(dialog,android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                        assertTrue("Right still focuses category",category.hasFocus());
                        category.setSelection(FontListNavigation.categoryIndex("display"));
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals("Category also filters installed fonts",0,list.getCount());
                        assertFalse(jump.isEnabled());
                        category.setSelection(FontListNavigation.categoryIndex("serif"));
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals(3,list.getCount());
                        if(fontHeaderScroll(search).getParent()==list.getParent()){
                            assertSame("Installed actions must be outside the clipped header",
                                    list.getParent(),selectAll.getParent().getParent());
                            android.graphics.Rect listRect=new android.graphics.Rect();
                            assertTrue(list.getGlobalVisibleRect(listRect));
                            for(Button control:new Button[]{selectAll,remove}){
                                android.graphics.Rect rect=new android.graphics.Rect();
                                assertTrue(control.getGlobalVisibleRect(rect));
                                assertEquals("Installed action must not be clipped",control.getHeight(),rect.height());
                                assertTrue("Installed action must stay above the list",rect.bottom<=listRect.top);
                            }
                        }
                        selectAll.performClick();
                        assertTrue(remove.isEnabled());
                    });
                    android.app.AlertDialog[] confirmation=new android.app.AlertDialog[1];
                    scenario.onActivity(a->confirmation[0]=b.removeMarked());
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertNotNull(confirmation[0]);
                        assertTrue(confirmation[0].isShowing());
                        View decor=confirmation[0].getWindow().getDecorView();
                        int uiMode=a.getResources().getConfiguration().uiMode;
                        boolean television=(uiMode & android.content.res.Configuration.UI_MODE_TYPE_MASK)
                                ==android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
                                ||a.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK);
                        Button cancel=television?confirmation[0].getButton(android.app.AlertDialog.BUTTON_NEGATIVE)
                                :decor.findViewWithTag("font-remove:cancel");
                        Button confirm=television?confirmation[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                                :decor.findViewWithTag("font-remove:confirm");
                        assertNotNull(cancel);
                        assertNotNull(confirm);
                        android.graphics.Rect cancelRect=assertFullyVisibleRemovalButton(cancel);
                        android.graphics.Rect confirmRect=assertFullyVisibleRemovalButton(confirm);
                        assertFalse("Removal buttons must not overlap",android.graphics.Rect.intersects(cancelRect,confirmRect));
                        assertTrue(cancel.performClick());
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertFalse("Cancel must close the confirmation",confirmation[0].isShowing());
                        assertTrue(dialog.isShowing());
                        assertEquals("Cancel must keep every installed font",3,store.installed().size());
                        search.setText("Navigation Font 01");
                        assertEquals(1,list.getCount());
                        assertEquals("Remove selected (1)",remove.getText().toString());
                        search.setText("Navigation Font 00");
                        assertEquals(1,list.getCount());
                        assertFalse("A hidden font must not remain marked for deletion",remove.isEnabled());
                        search.setText("");
                        assertFalse("Clearing the filter must not restore hidden marks",remove.isEnabled());
                        assertTrue("Search can be focused",search.requestFocus());
                    });
                    instrumentation.waitForIdleSync();
                    // A remote center press must be able to open a live text
                    // input session, even though the window started without IME.
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                    boolean[] inputActive={false};
                    for(int i=0;i<100&&!inputActive[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            android.view.inputmethod.InputMethodManager ime=
                                    (android.view.inputmethod.InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
                            inputActive[0]=ime!=null&&ime.isActive(search);
                        });
                        if(!inputActive[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Search must establish an IME input connection",inputActive[0]);
                    if(android.os.Build.VERSION.SDK_INT>=30){
                        boolean[] keyboardVisible={false};
                        for(int i=0;i<100&&!keyboardVisible[0];i++){
                            instrumentation.waitForIdleSync();
                            scenario.onActivity(a->{
                                android.view.WindowInsets insets=dialog.getWindow().getDecorView().getRootWindowInsets();
                                keyboardVisible[0]=insets!=null&&insets.isVisible(android.view.WindowInsets.Type.ime());
                            });
                            if(!keyboardVisible[0])android.os.SystemClock.sleep(50);
                        }
                        assertTrue("D-pad center must display the soft keyboard",keyboardVisible[0]);
                    }
                    instrumentation.sendStringSync("music");
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals("music",search.getText().toString());
                        search.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertTrue("Search must keep the manager open",dialog.isShowing());
                        assertEquals("Search keeps the filter","music",search.getText().toString());
                        assertFalse("Search moves focus away from the editor",search.hasFocus());
                    });
                    if(android.os.Build.VERSION.SDK_INT>=30){
                        boolean[] hidden={false};
                        for(int i=0;i<100&&!hidden[0];i++){
                            instrumentation.waitForIdleSync();
                            scenario.onActivity(a->{
                                android.view.WindowInsets insets=dialog.getWindow().getDecorView().getRootWindowInsets();
                                hidden[0]=insets!=null&&!insets.isVisible(android.view.WindowInsets.Type.ime());
                            });
                            if(!hidden[0])android.os.SystemClock.sleep(50);
                        }
                        assertTrue("Keyboard must close before touch test",hidden[0]);
                        instrumentation.setInTouchMode(true);
                        scenario.onActivity(a->search.performClick());
                        boolean[] shown={false};
                        for(int i=0;i<100&&!shown[0];i++){
                            instrumentation.waitForIdleSync();
                            scenario.onActivity(a->{
                                android.view.WindowInsets insets=dialog.getWindow().getDecorView().getRootWindowInsets();
                                shown[0]=insets!=null&&insets.isVisible(android.view.WindowInsets.Type.ime());
                            });
                            if(!shown[0])android.os.SystemClock.sleep(50);
                        }
                        assertTrue("Touch must display the soft keyboard",shown[0]);
                        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
                        boolean[] backHidden={false};
                        for(int i=0;i<100&&!backHidden[0];i++){
                            instrumentation.waitForIdleSync();
                            scenario.onActivity(a->{
                                android.view.WindowInsets insets=dialog.getWindow().getDecorView().getRootWindowInsets();
                                backHidden[0]=insets!=null&&!insets.isVisible(android.view.WindowInsets.Type.ime());
                            });
                            if(!backHidden[0])android.os.SystemClock.sleep(50);
                        }
                        assertTrue("Back must close the keyboard",backHidden[0]);
                        scenario.onActivity(a->{
                            assertTrue("Back must leave the manager open",dialog.isShowing());
                            assertEquals("Back keeps the live filter","music",search.getText().toString());
                        });
                    }
                    instrumentation.setInTouchMode(false);
                    scenario.onActivity(a->{
                        assertTrue(clearSearch.isShown());
                        assertSame(clearSearch,search.focusSearch(View.FOCUS_RIGHT));
                        assertTrue(clearSearch.requestFocus());
                    });
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals("",search.getText().toString());
                        assertEquals(3,list.getCount());
                        assertFalse(clearSearch.isShown());
                        assertFalse(search.hasFocus());
                    });
                    // Revoke online access and exercise both local installed faces and an older cached preview.
                    android.widget.CheckBox allow=fontBrowserField(b,"allowOnline",android.widget.CheckBox.class);
                    scenario.onActivity(a->{
                        search.setText("");allow.setChecked(false);
                        assertEquals(View.VISIBLE,previews.getVisibility());previews.setChecked(true);
                        assertEquals(View.VISIBLE,previewFrame.getVisibility());
                        assertTrue(previewFrame.findViewWithTag("font-preview:label").isShown());
                        assertTrue(installed.isChecked());
                    });
                    boolean[] localPreview={false};
                    for(int i=0;i<100&&!localPreview[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            View row=list.getChildAt(0);
                            TextView sample=row==null?null:row.findViewById(android.R.id.text2);
                            localPreview[0]=sample!=null&&defaultPreview.contentEquals(sample.getText());
                        });
                        if(!localPreview[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Installed font must preview offline from local WOFF",localPreview[0]);
                    scenario.onActivity(a->assertTrue(previewText.requestFocus()));
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                    boolean[] previewInputActive={false};
                    for(int i=0;i<100&&!previewInputActive[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)
                                    a.getSystemService(Context.INPUT_METHOD_SERVICE);
                            previewInputActive[0]=ime!=null&&ime.isActive(previewText);
                        });
                        if(!previewInputActive[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("D-pad must open the preview editor keyboard",previewInputActive[0]);
                    scenario.onActivity(a->{
                        previewText.setText("Piano & drums 123");
                        View row=list.getChildAt(0);
                        TextView sample=row==null?null:row.findViewById(android.R.id.text2);
                        assertNotNull(sample);assertEquals("Piano & drums 123",sample.getText().toString());
                        previewText.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
                        assertFalse(previewText.hasFocus());
                    });
                    scenario.onActivity(a->{
                        installed.performClick();assertFalse(installed.isChecked());
                        assertEquals(FontListNavigation.categoryIndex("serif"),category.getSelectedItemPosition());
                        assertEquals(View.VISIBLE,previews.getVisibility());
                        search.setText("Navigation Font 10");
                    });
                    boolean[] cachedPreview={false};
                    for(int i=0;i<100&&!cachedPreview[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            View row=list.getChildAt(0);
                            TextView sample=row==null?null:row.findViewById(android.R.id.text2);
                            cachedPreview[0]=sample!=null&&"Piano & drums 123".contentEquals(sample.getText());
                        });
                        if(!cachedPreview[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Cached preview must be available after revoking online access",cachedPreview[0]);
                    scenario.onActivity(a->{
                        previews.setChecked(false);assertEquals(View.GONE,previewFrame.getVisibility());
                        previews.setChecked(true);assertEquals("Piano & drums 123",previewText.getText().toString());
                        OnlineFontBrowser reopened=new OnlineFontBrowser(a,store,new OnlineFontBrowser.SessionOptions(),new OnlineFontBrowser.Listener(){
                            @Override public void removed(java.util.List<String> keys){}
                            @Override public void closed(){}
                        });
                        try{assertEquals("Piano & drums 123",fontBrowserField(reopened,"options",OnlineFontBrowser.SessionOptions.class).previewText);}
                        catch(ReflectiveOperationException e){throw new AssertionError(e);}
                        previewText.setText("");
                        View row=list.getChildAt(0);
                        TextView sample=row==null?null:row.findViewById(android.R.id.text2);
                        assertNotNull(sample);assertEquals(defaultPreview,sample.getText().toString());
                        assertFalse(appPrefs.contains(OnlineFontBrowser.PREVIEW_TEXT_KEY));
                        OnlineFontBrowser afterClear=new OnlineFontBrowser(a,store,new OnlineFontBrowser.SessionOptions(),new OnlineFontBrowser.Listener(){
                            @Override public void removed(java.util.List<String> keys){}
                            @Override public void closed(){}
                        });
                        try{assertEquals(OnlineFontBrowser.DEFAULT_PREVIEW_TEXT,fontBrowserField(afterClear,"options",OnlineFontBrowser.SessionOptions.class).previewText);}
                        catch(ReflectiveOperationException e){throw new AssertionError(e);}
                    });
                }finally{scenario.onActivity(a->dialog.dismiss());}
            }
        }finally{
            prefs.edit().clear().commit();
            android.content.SharedPreferences.Editor restore=appPrefs.edit();
            if(hadServer)restore.putString("server",previousServer);else restore.remove("server");
            if(hadPlayer)restore.putString("player_id",previousPlayer);else restore.remove("player_id");
            if(hadPreviewText)restore.putString(OnlineFontBrowser.PREVIEW_TEXT_KEY,previousPreviewText);
            else restore.remove(OnlineFontBrowser.PREVIEW_TEXT_KEY);
            restore.commit();
            if(previous==null)cacheFile.delete();
            else try(java.io.FileOutputStream out=new java.io.FileOutputStream(cacheFile)){out.write(previous);}
            for(int i=0;i<3;i++)store.remove(String.format(java.util.Locale.ROOT,"navigation-font-%02d",i));
            new java.io.File(dir,"downloaded-fonts").delete();
            dir.delete();
        }
    }

    @Test public void fontConsentUsesSettingsStyleWithoutGrantingPermission() throws Exception {
        Context context=ApplicationProvider.getApplicationContext();
        android.content.SharedPreferences prefs=context.getSharedPreferences("online_font_privacy",0);
        android.content.SharedPreferences appPrefs=context.getSharedPreferences("material_now_playing",0);
        boolean hadServer=appPrefs.contains("server"),hadPlayer=appPrefs.contains("player_id");
        String oldServer=appPrefs.getString("server",null),oldPlayer=appPrefs.getString("player_id",null);
        java.io.File dir=java.io.File.createTempFile("consent-fonts-","",context.getCacheDir());
        assertTrue(dir.delete());assertTrue(dir.mkdir());
        try{
            prefs.edit().clear().commit();
            appPrefs.edit().putString("server","127.0.0.1:1").remove("player_id").commit();
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                OnlineFontBrowser[] browser=new OnlineFontBrowser[1];
                scenario.onActivity(a->{
                    browser[0]=new OnlineFontBrowser(a,new DownloadedFontStore(dir),new OnlineFontBrowser.SessionOptions(),new OnlineFontBrowser.Listener(){
                        @Override public void removed(java.util.List<String> keys){}
                        @Override public void closed(){}
                    });browser[0].show();
                });
                OnlineFontBrowser b=browser[0];
                android.app.AlertDialog manager=fontBrowserField(b,"dialog",android.app.AlertDialog.class);
                android.app.AlertDialog consent=fontBrowserField(b,"consentDialog",android.app.AlertDialog.class);
                try{
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    scenario.onActivity(a->{
                        assertTrue(consent.isShowing());
                        assertFalse(new FontsourceConsent(a).enabled());
                        TextView title=consent.getWindow().getDecorView().findViewWithTag("font-consent:title");
                        TextView message=consent.findViewById(android.R.id.message);
                        assertNotNull(title);assertNotNull(message);
                        assertEquals(a.settingsTextColor(),title.getCurrentTextColor());
                        assertEquals(a.settingsTextColor(),message.getCurrentTextColor());
                        assertEquals(FontsourceConsent.NOTICE,message.getText().toString());
                        for(int which:new int[]{android.app.AlertDialog.BUTTON_NEGATIVE,
                                android.app.AlertDialog.BUTTON_NEUTRAL,android.app.AlertDialog.BUTTON_POSITIVE})
                            assertTrue(consent.getButton(which).getBackground() instanceof android.graphics.drawable.StateListDrawable);
                        Button cancel=consent.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
                        android.graphics.Rect cancelBounds=new android.graphics.Rect();
                        android.graphics.Rect enableBounds=new android.graphics.Rect();
                        assertTrue(cancel.getGlobalVisibleRect(cancelBounds));
                        assertTrue(consent.getButton(android.app.AlertDialog.BUTTON_POSITIVE).getGlobalVisibleRect(enableBounds));
                        assertTrue("Cancel and Enable must have a visible gap",
                            cancelBounds.right<enableBounds.left||enableBounds.right<cancelBounds.left||
                            cancelBounds.bottom<enableBounds.top||enableBounds.bottom<cancelBounds.top);
                        cancel.performClick();
                        assertTrue(manager.isShowing());assertFalse(new FontsourceConsent(a).enabled());
                    });
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    android.widget.CheckBox allow=fontBrowserField(b,"allowOnline",android.widget.CheckBox.class);
                    scenario.onActivity(a->allow.performClick());
                    android.app.AlertDialog reopened=fontBrowserField(b,"consentDialog",android.app.AlertDialog.class);
                    scenario.onActivity(a->reopened.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick());
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    android.app.AlertDialog privacy=fontBrowserField(b,"privacyDialog",android.app.AlertDialog.class);
                    scenario.onActivity(a->{
                        assertTrue(privacy.isShowing());
                        TextView title=privacy.getWindow().getDecorView().findViewWithTag("font-privacy:title");
                        TextView message=privacy.findViewById(android.R.id.message);
                        assertNotNull(title);assertNotNull(message);
                        assertEquals(a.settingsTextColor(),title.getCurrentTextColor());
                        assertEquals(a.settingsTextColor(),message.getCurrentTextColor());
                        assertTrue(message.getText().toString().contains(FontsourceConsent.POLICY_URL));
                        for(int which:new int[]{android.app.AlertDialog.BUTTON_POSITIVE,android.app.AlertDialog.BUTTON_NEUTRAL})
                            assertTrue(privacy.getButton(which).getBackground() instanceof android.graphics.drawable.StateListDrawable);
                        privacy.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
                        assertTrue(manager.isShowing());assertFalse(new FontsourceConsent(a).enabled());
                    });
                }finally{scenario.onActivity(a->manager.dismiss());}
            }
        }finally{
            prefs.edit().clear().commit();
            android.content.SharedPreferences.Editor restore=appPrefs.edit();
            if(hadServer)restore.putString("server",oldServer);else restore.remove("server");
            if(hadPlayer)restore.putString("player_id",oldPlayer);else restore.remove("player_id");
            restore.commit();dir.delete();
        }
    }

        private static void assertCompactFontRow(android.widget.ListView list){
        View row=list.getAdapter().getView(0,null,list);
        assertEquals(View.GONE,row.findViewById(android.R.id.text2).getVisibility());
        float density=list.getResources().getDisplayMetrics().density;
        row.measure(View.MeasureSpec.makeMeasureSpec(Math.round(600*density),View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        assertEquals("Rows without previews should have the same compact height",
            Math.round(40*density),row.getMeasuredHeight());
        }

        private static android.widget.ScrollView fontHeaderScroll(EditText search){
        android.view.ViewParent parent=search.getParent();
        while(parent!=null&&!(parent instanceof android.widget.ScrollView))parent=parent.getParent();
        assertNotNull("Search must belong to a scrollable header",parent);
        return (android.widget.ScrollView)parent;
    }

    @Test public void fontManagerShowsSideControlsOnShortLandscape() throws Exception {
        Context context=ApplicationProvider.getApplicationContext();
        android.util.DisplayMetrics metrics=context.getResources().getDisplayMetrics();
        boolean landscape=FontListNavigation.sideBySide(Math.round(metrics.widthPixels/metrics.density),
                Math.round(metrics.heightPixels/metrics.density));
        boolean required="true".equals(InstrumentationRegistry.getArguments().getString("fontLandscapeRequired"));
        if(!required)org.junit.Assume.assumeTrue("Requires a wide, short emulator window",landscape);
        android.app.Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
        android.content.SharedPreferences prefs=context.getSharedPreferences("online_font_privacy",0);
        android.content.SharedPreferences appPrefs=context.getSharedPreferences("material_now_playing",0);
        boolean hadServer=appPrefs.contains("server"),hadPlayer=appPrefs.contains("player_id");
        String oldServer=appPrefs.getString("server",null),oldPlayer=appPrefs.getString("player_id",null);
        java.io.File cacheFile=new java.io.File(context.getFilesDir(),"fontsource-catalogue.json");
        byte[] previous=null;
        if(cacheFile.exists())try(java.io.FileInputStream in=new java.io.FileInputStream(cacheFile)){
            previous=FontsourceClient.read(in,FontsourceClient.MAX_JSON+4096);
        }
        java.io.File dir=java.io.File.createTempFile("side-fonts-","",context.getCacheDir());
        assertTrue(dir.delete());assertTrue(dir.mkdir());
        try{
            prefs.edit().clear().commit();
            appPrefs.edit().putString("server","127.0.0.1:1").remove("player_id").commit();
            new FontsourceConsent(context).setEnabled(true);
            org.json.JSONArray fonts=new org.json.JSONArray();
            for(int i=0;i<20;i++)fonts.put(new org.json.JSONObject()
                    .put("id",String.format(java.util.Locale.ROOT,"side-test-%02d",i))
                    .put("family",String.format(java.util.Locale.ROOT,"Side Test %02d",i))
                    .put("type","google").put("category","serif"));
            new FontCatalogueCache(context.getFilesDir()).refresh((u,t,l)->
                    new FontsourceClient.Response(200,"side-test",fonts.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    true,System.currentTimeMillis());
            instrumentation.setInTouchMode(false);
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                if(required)scenario.onActivity(a->a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
                boolean[] landscapeReady={false};
                for(int i=0;i<100&&!landscapeReady[0];i++){
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        android.util.DisplayMetrics m=a.getResources().getDisplayMetrics();
                        landscapeReady[0]=FontListNavigation.sideBySide(Math.round(m.widthPixels/m.density),
                                Math.round(m.heightPixels/m.density));
                    });
                    if(!landscapeReady[0])android.os.SystemClock.sleep(50);
                }
                assertTrue("Landscape test requires a wide, short activity",landscapeReady[0]);
                OnlineFontBrowser[] browser=new OnlineFontBrowser[1];
                scenario.onActivity(a->{
                    browser[0]=new OnlineFontBrowser(a,new DownloadedFontStore(dir),new OnlineFontBrowser.SessionOptions(),new OnlineFontBrowser.Listener(){
                        @Override public void removed(java.util.List<String> keys){}
                        @Override public void closed(){}
                    });browser[0].show();
                });
                OnlineFontBrowser b=browser[0];
                android.app.AlertDialog dialog=fontBrowserField(b,"dialog",android.app.AlertDialog.class);
                android.widget.ListView list=fontBrowserField(b,"list",android.widget.ListView.class);
                EditText search=fontBrowserField(b,"search",EditText.class);
                Button jump=fontBrowserField(b,"jumpTo",Button.class);
                View category=fontBrowserField(b,"category",View.class);
                android.widget.CheckBox previews=fontBrowserField(b,"showPreviews",android.widget.CheckBox.class);
                EditText previewText=fontBrowserField(b,"previewText",EditText.class);
                View previewFrame=fontBrowserField(b,"previewTextFrame",View.class);
                TextView count=fontBrowserField(b,"countStatus",TextView.class);
                View privacy=fontBrowserField(b,"allowOnline",View.class);
                android.widget.CheckBox installed=fontBrowserField(b,"installedOnly",android.widget.CheckBox.class);
                try{
                    boolean[] ready={false};
                    for(int i=0;i<100&&!ready[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->ready[0]=list.getCount()==20&&jump.isEnabled());
                        if(!ready[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Cached font list must load",ready[0]);
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        android.graphics.Rect listRect=new android.graphics.Rect();assertTrue(list.getGlobalVisibleRect(listRect));
                        for(View control:new View[]{privacy,installed,search,category,jump,previews}){
                            android.graphics.Rect rect=new android.graphics.Rect();
                            assertTrue("Control must be visible",control.getGlobalVisibleRect(rect));
                            assertEquals("Control must not be clipped",control.getHeight(),rect.height());
                            assertTrue("Controls must be to the left of the list",rect.right<=listRect.left);
                        }
                        assertEquals("20 shown · 20 catalogue families",count.getText().toString());
                        // Typical full-catalogue counts including the explanation must fit on TV.
                        count.setText("1982 shown · 1995 catalogue · 13 built in");
                        android.graphics.Rect searchFrame=new android.graphics.Rect(),categoryFrame=new android.graphics.Rect(),jumpRect=new android.graphics.Rect();
                        assertTrue(((View)search.getParent()).getGlobalVisibleRect(searchFrame));
                        assertTrue(((View)category.getParent()).getGlobalVisibleRect(categoryFrame));
                        assertTrue(jump.getGlobalVisibleRect(jumpRect));
                        int gap=Math.round(8*a.getResources().getDisplayMetrics().density);
                        assertTrue("Search and category need vertical separation",categoryFrame.top-searchFrame.bottom>=gap-1);
                        assertTrue("Category and Jump need horizontal separation",jumpRect.left-categoryFrame.right>=gap-1);
                        android.widget.ScrollView header=fontHeaderScroll(search);
                        assertFalse("Normal TV controls must fit without scrolling",header.canScrollVertically(1));
                        assertTrue(list.requestFocus());list.setSelectionFromTop(8,0);
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        android.widget.ScrollView header=fontHeaderScroll(search);
                        assertFalse("Full catalogue counts must fit after layout",header.canScrollVertically(1));
                        previews.setChecked(true);
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        android.widget.ScrollView header=fontHeaderScroll(search);
                        assertTrue("Preview input must be visible",previewFrame.isShown());
                        android.graphics.Rect field=new android.graphics.Rect(),checkbox=new android.graphics.Rect(),tab=new android.graphics.Rect();
                        assertTrue(previewText.getGlobalVisibleRect(field));
                        assertTrue(previews.getGlobalVisibleRect(checkbox));
                        assertTrue(installed.getGlobalVisibleRect(tab));
                        assertTrue("Preview field follows checkbox",field.top>=checkbox.bottom);
                        assertTrue("Preview field precedes tabs",field.bottom<=tab.top);
                        assertFalse("TV controls must fit with preview input",header.canScrollVertically(1));
                        previews.setChecked(false);
                    });
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertEquals(8,list.getSelectedItemPosition());
                        fontBrowserKey(dialog,android.view.KeyEvent.KEYCODE_DPAD_LEFT);
                        assertTrue("Left must focus Jump to",jump.hasFocus());
                    });
                    instrumentation.waitForIdleSync();
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertTrue("Right returns to the list",list.hasFocus());
                        assertEquals("Returning retains the selected font",8,list.getSelectedItemPosition());
                        a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                    });
                    boolean[] stacked={false};
                    for(int i=0;i<100&&!stacked[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            try{stacked[0]=!fontBrowserField(b,"sideBySide",Boolean.class);}
                            catch(ReflectiveOperationException e){throw new AssertionError(e);}
                        });
                        if(!stacked[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Portrait must switch to stacked controls",stacked[0]);
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertTrue("List retains focus on rotation",list.hasFocus());
                        assertEquals("Rotation retains the selected font",8,list.getSelectedItemPosition());
                        a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                    });
                    boolean[] sideAgain={false};
                    for(int i=0;i<100&&!sideAgain[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            try{sideAgain[0]=fontBrowserField(b,"sideBySide",Boolean.class);}
                            catch(ReflectiveOperationException e){throw new AssertionError(e);}
                        });
                        if(!sideAgain[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Landscape must restore side controls",sideAgain[0]);
                    instrumentation.waitForIdleSync();
                    scenario.onActivity(a->{
                        assertTrue(list.hasFocus());assertEquals(8,list.getSelectedItemPosition());
                        installed.performClick();assertTrue(installed.isChecked());
                        installed.performClick();assertFalse(installed.isChecked());
                        assertTrue(search.requestFocus());
                    });
                    instrumentation.waitForIdleSync();
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                    boolean[] inputActive={false};
                    for(int i=0;i<100&&!inputActive[0];i++){
                        instrumentation.waitForIdleSync();
                        scenario.onActivity(a->{
                            android.view.inputmethod.InputMethodManager ime=
                                    (android.view.inputmethod.InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
                            inputActive[0]=ime!=null&&ime.isActive(search);
                        });
                        if(!inputActive[0])android.os.SystemClock.sleep(50);
                    }
                    assertTrue("Side-panel search must connect to the keyboard",inputActive[0]);
                    if(android.os.Build.VERSION.SDK_INT>=30){
                        boolean[] keyboardVisible={false};
                        for(int i=0;i<100&&!keyboardVisible[0];i++){
                            instrumentation.waitForIdleSync();
                            scenario.onActivity(a->{
                                android.view.WindowInsets insets=dialog.getWindow().getDecorView().getRootWindowInsets();
                                keyboardVisible[0]=insets!=null&&insets.isVisible(android.view.WindowInsets.Type.ime());
                            });
                            if(!keyboardVisible[0])android.os.SystemClock.sleep(50);
                        }
                        assertTrue("Side-panel search must show the keyboard",keyboardVisible[0]);
                    }
                    scenario.onActivity(a->{
                        try{assertTrue("IME must not switch the layout while search is focused",
                                fontBrowserField(b,"sideBySide",Boolean.class));}
                        catch(ReflectiveOperationException e){throw new AssertionError(e);}
                    });
                }finally{scenario.onActivity(a->dialog.dismiss());}
            }
        }finally{
            prefs.edit().clear().commit();
            android.content.SharedPreferences.Editor restore=appPrefs.edit();
            if(hadServer)restore.putString("server",oldServer);else restore.remove("server");
            if(hadPlayer)restore.putString("player_id",oldPlayer);else restore.remove("player_id");
            restore.commit();
            if(previous==null)cacheFile.delete();
            else try(java.io.FileOutputStream out=new java.io.FileOutputStream(cacheFile)){out.write(previous);}
            dir.delete();
        }
    }

    @Test public void fontBrowserPreferencesSurviveRecreationButNotNewActivitySession() throws Exception {
        java.lang.reflect.Field field=MainActivity.class.getDeclaredField("fontBrowserSession");
        field.setAccessible(true);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(activity->{
                OnlineFontBrowser.SessionOptions options=fontSession(field,activity);
                assertFalse(options.showPreviews);
                assertEquals("all",options.category);
                options.showPreviews=true;
                options.setCategory("serif");
            });
            scenario.recreate();
            scenario.onActivity(activity->{
                OnlineFontBrowser.SessionOptions options=fontSession(field,activity);
                assertTrue(options.showPreviews);
                assertEquals("serif",options.category);
            });
        }
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(activity->{
                OnlineFontBrowser.SessionOptions options=fontSession(field,activity);
                assertFalse(options.showPreviews);
                assertEquals("all",options.category);
            });
        }
    }

    private static OnlineFontBrowser.SessionOptions fontSession(java.lang.reflect.Field field,MainActivity activity){
        try{return (OnlineFontBrowser.SessionOptions)field.get(activity);}
        catch(IllegalAccessException e){throw new AssertionError(e);}
    }

    private static android.graphics.Rect assertFullyVisibleRemovalButton(Button control){
        android.graphics.Rect bounds=new android.graphics.Rect();
        assertTrue(control.getGlobalVisibleRect(bounds));
        assertEquals("Removal action width must be fully visible",control.getWidth(),bounds.width());
        assertEquals("Removal action height must be fully visible",control.getHeight(),bounds.height());
        return bounds;
    }

    private static <T> T fontBrowserField(OnlineFontBrowser browser,String name,Class<T> type)
            throws ReflectiveOperationException {
        java.lang.reflect.Field field=OnlineFontBrowser.class.getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(browser));
    }

    private static void fontBrowserKey(android.app.AlertDialog dialog,int key){
        assertTrue(dialog.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,key)));
        dialog.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,key));
    }
}
