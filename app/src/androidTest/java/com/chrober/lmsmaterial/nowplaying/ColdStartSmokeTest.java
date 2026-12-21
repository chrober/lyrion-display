package com.chrober.lmsmaterial.nowplaying;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.ListView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Ensure cold-start WebView preparation never bypasses the HTTP trust gate. */
@RunWith(AndroidJUnit4.class)
public final class ColdStartSmokeTest {
    @Test public void preparedWebViewDoesNotNavigateUntilMaterialProbeSucceeds()
            throws Exception {
        try (Loopback fixture = new Loopback(true);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("HTTP preflight should reach loopback test server",
                    fixture.probeReceived.await(10, TimeUnit.SECONDS));
            scenario.onActivity(activity -> {
                WebView prepared = (WebView) field(activity, "browser");
                assertNotNull("WebView should be prepared while probe is pending", prepared);
                assertNull("Unverified WebView must not navigate", prepared.getUrl());
            });
            assertEquals("Only the native preflight should have requested the server",
                    1, fixture.requests.get());
            fixture.releaseProbe.countDown();
            assertTrue("WebView should navigate after a verified probe response",
                    fixture.webViewRequest.await(10, TimeUnit.SECONDS));
        }
    }

    @Test public void playerPickerChangesOnlyTheDisplayedPlayer() throws Exception {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        try (Loopback fixture = new Loopback(false);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            await(scenario, activity -> Boolean.TRUE.equals(field(activity, "browserReady")));
            AtomicReference<WebView> original = new AtomicReference<>();
            scenario.onActivity(activity -> {
                original.set((WebView) field(activity, "browser"));
                Button control = playerSwitch(activity);
                assertNotNull(control);
                assertFalse("Keep the overlay hidden at rest", control.isShown());
                press(activity, KeyEvent.KEYCODE_DPAD_UP);
                assertTrue(control.isShown());
                View gear = (View) field(activity, "gearButton");
                assertTrue("The gear retains initial D-pad focus", gear.hasFocus());
                press(activity, KeyEvent.KEYCODE_DPAD_LEFT);
                assertTrue("Left focuses the player switch", control.hasFocus());
                assertEquals("Both controls have the same height",
                    gear.getLayoutParams().height, control.getLayoutParams().height);
                assertInsetFocusOutline(gear, gear.getLayoutParams().height);
                assertInsetFocusOutline(control, 2 * control.getLayoutParams().height);
                press(activity, KeyEvent.KEYCODE_DPAD_CENTER);
            });
            await(scenario, ColdStartSmokeTest::pickerReady);
            scenario.onActivity(activity -> {
                assertEquals("Living Room", playerSwitch(activity).getText().toString());
                AlertDialog picker = (AlertDialog) field(activity, "playerPicker");
                Button cancel = picker.getButton(AlertDialog.BUTTON_NEGATIVE);
                assertTrue("Cancel uses the Settings focus background",
                    cancel.getBackground() instanceof android.graphics.drawable.StateListDrawable);
                assertEquals(0, picker.getListView().getCheckedItemPosition());
                assertEquals("test-player", fixture.prefs.getString("player_id", ""));
            });
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(scenario, activity -> field(activity, "playerPicker") == null);
            scenario.onActivity(activity -> {
                assertFalse(activity.isFinishing());
                assertSame(original.get(), field(activity, "browser"));
                assertEquals("test-player", fixture.prefs.getString("player_id", ""));
                assertEquals(fixture.origin, fixture.prefs.getString("server", ""));
                assertTrue(playerSwitch(activity).performClick());
            });
            await(scenario, ColdStartSmokeTest::pickerReady);
            scenario.onActivity(activity -> {
                ListView choices = ((AlertDialog) field(activity, "playerPicker")).getListView();
                assertTrue(choices.performItemClick(null, 1, choices.getItemIdAtPosition(1)));
                assertSame("Reuse the trusted WebView", original.get(), field(activity, "browser"));
                assertEquals("Kitchen", playerSwitch(activity).getText().toString());
                assertEquals("test-second", fixture.prefs.getString("player_id", ""));
                assertEquals(fixture.origin, fixture.prefs.getString("server", ""));
                assertFalse(fixture.prefs.getBoolean("show_player_name", true));
            });
            assertTrue("Navigate to the selected player", fixture.switchedPlayer.await(10, TimeUnit.SECONDS));
            scenario.onActivity(activity -> press(activity, KeyEvent.KEYCODE_MENU));
            await(scenario, activity -> Boolean.FALSE.equals(field(activity, "displayVisible")));
        }
    }

    @Test public void oneTapOpensEachUnfocusedDisplayControl() throws Exception {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        try (Loopback fixture = new Loopback(false);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            await(scenario, activity -> Boolean.TRUE.equals(field(activity, "browserReady"))
                    && ((View) field(activity, "browser")).hasWindowFocus());
            tap(scenario, "browser");
            await(scenario, activity -> playerSwitch(activity).isShown()
                    && playerSwitch(activity).isLaidOut());
            scenario.onActivity(activity -> assertFalse(playerSwitch(activity).hasFocus()));
            tap(scenario, "playerSwitchButton");
            await(scenario, ColdStartSmokeTest::pickerReady);
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(scenario, activity -> field(activity, "playerPicker") == null
                    && ((View) field(activity, "gearButton")).hasWindowFocus());
            scenario.onActivity(activity -> assertFalse(((View) field(activity, "gearButton")).hasFocus()));
            tap(scenario, "gearButton");
            await(scenario, activity -> Boolean.FALSE.equals(field(activity, "displayVisible")));
        } finally {
            InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        }
    }

    private static void tap(ActivityScenario<MainActivity> scenario, String target) {
        int[] center = new int[2];
        scenario.onActivity(activity -> {
            View view = (View) field(activity, target);
            assertTrue(view.isShown());
            view.getLocationOnScreen(center);
            center[0] += view.getWidth() / 2;
            center[1] += view.getHeight() / 2;
        });
        long start = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, center[0], center[1], 0);
            try {
                event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                InstrumentationRegistry.getInstrumentation().sendPointerSync(event);
            } finally {
                event.recycle();
            }
        }
    }

    private static void assertInsetFocusOutline(View control, int width) {
        int height = control.getLayoutParams().height;
        int inset = Math.round(height * 3f / 56);
        Drawable background = control.getBackground().getConstantState().newDrawable().mutate();
        background.setBounds(0, 0, width, height);
        Bitmap resting = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        background.setState(new int[]{android.R.attr.state_enabled});
        background.draw(new Canvas(resting));
        Bitmap focused = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        background.setState(new int[]{android.R.attr.state_enabled, android.R.attr.state_focused});
        background.draw(new Canvas(focused));
        int[][] sides = {{0, height / 2, inset, 0}, {width - 1, height / 2, -inset, 0},
                {width / 2, 0, 0, inset}, {width / 2, height - 1, 0, -inset}};
        for (int[] side : sides) {
            assertEquals("The focus outline must leave the outer edge unchanged",
                    resting.getPixel(side[0], side[1]), focused.getPixel(side[0], side[1]));
            assertNotEquals("The focus outline must be visible inside every edge",
                    resting.getPixel(side[0] + side[2], side[1] + side[3]),
                    focused.getPixel(side[0] + side[2], side[1] + side[3]));
        }
    }

    private interface Condition { boolean ready(MainActivity activity); }

    private static void await(ActivityScenario<MainActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 10000;
        AtomicBoolean ready = new AtomicBoolean();
        do {
            scenario.onActivity(activity -> ready.set(condition.ready(activity)));
            if (ready.get()) return;
            SystemClock.sleep(25);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Timed out waiting for the Now Playing display or player picker");
    }

    private static boolean pickerReady(MainActivity activity) {
        AlertDialog picker = (AlertDialog) field(activity, "playerPicker");
        return picker != null && picker.isShowing() && picker.getListView().hasWindowFocus()
                && picker.getListView().getCount() == 2;
    }

    private static Button playerSwitch(MainActivity activity) {
        return activity.findViewById(android.R.id.content).findViewWithTag("display:player-switch");
    }

    private static void press(MainActivity activity, int key) {
        assertTrue(activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key)));
        assertTrue(activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key)));
    }

    private static Object field(MainActivity activity, String name) {
        try {
            Field field = MainActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(activity);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Cannot inspect " + name, error);
        }
    }

    private static final class Loopback implements AutoCloseable {
        final ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        final String origin = "http://127.0.0.1:" + server.getLocalPort();
        final CountDownLatch probeReceived = new CountDownLatch(1);
        final CountDownLatch releaseProbe = new CountDownLatch(1);
        final CountDownLatch webViewRequest = new CountDownLatch(1);
        final CountDownLatch switchedPlayer = new CountDownLatch(1);
        final AtomicInteger requests = new AtomicInteger();
        final AtomicReference<Throwable> serverFailure = new AtomicReference<>();
        final SharedPreferences prefs;
        final Thread responder;

        Loopback(boolean gateProbe) throws IOException {
            Context app = ApplicationProvider.getApplicationContext();
            prefs = app.getSharedPreferences("material_now_playing", Context.MODE_PRIVATE);
            prefs.edit().clear().putString("server", origin).putString("player_id", "test-player")
                    .putBoolean("show_player_name", false).commit();
            if (!gateProbe) releaseProbe.countDown();
            responder = new Thread(this::serve, "lyrion-qa-probe-server");
            responder.setDaemon(true);
            responder.start();
        }

        private void serve() {
            try {
                while (!server.isClosed()) {
                    try (Socket client = server.accept()) {
                        client.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(
                                client.getInputStream(), StandardCharsets.US_ASCII));
                        String request = input.readLine();
                        if (request == null) continue;
                        int length = 0;
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) {
                            if (line.regionMatches(true, 0, "Content-Length:", 0, 15))
                                length = Integer.parseInt(line.substring(15).trim());
                        }
                        if (request.startsWith("POST /jsonrpc.js ")) {
                            StringBuilder payload = new StringBuilder();
                            for (int index = 0; index < length; index++) payload.append((char) input.read());
                            org.json.JSONObject rpc = new org.json.JSONObject(payload.toString());
                            assertEquals("slim.request", rpc.getString("method"));
                            org.json.JSONArray params = rpc.getJSONArray("params");
                            assertEquals("", params.getString(0));
                            String command = params.getJSONArray(1).toString();
                            switch (command) {
                                case "[\"players\",\"0\",\"100\"]":
                                    respond(client, "application/json", "{\"result\":{\"players_loop\":["
                                            + "{\"playerid\":\"test-player\",\"name\":\"Living Room\"},"
                                            + "{\"playerid\":\"test-second\",\"name\":\"Kitchen\"}]}}");
                                    break;
                                case "[\"material-skin\",\"themes\",\"platform:android\"]":
                                case "[\"pref\",\"plugin.material-skin:defaults\",\"?\"]":
                                    respond(client, "application/json", "{\"result\":{}}");
                                    break;
                                default:
                                    fail("Display must only issue expected read-only requests: " + command);
                            }
                        } else {
                            if (requests.incrementAndGet() == 1) {
                                probeReceived.countDown();
                                if (!releaseProbe.await(20, TimeUnit.SECONDS)) return;
                            } else {
                                webViewRequest.countDown();
                            }
                            if (request.startsWith("GET /material/np-only?")) {
                                respond(client, "text/html", "<html><body><!-- msk--np-only -->"
                                        + "<script>location.replace('/material/' + location.search);</script>"
                                        + "</body></html>");
                                continue;
                            }
                            if (request.startsWith("GET /material/?player=test-second&"))
                                switchedPlayer.countDown();
                            respond(client, "text/html", "<html><body><div id='app'></div>"
                                    + "<!-- msk--np-only --></body></html>");
                        }
                    } catch (SocketException disconnected) {
                        // WebView can close a pending request when leaving the display.
                    }
                }
            } catch (Exception | AssertionError unexpected) {
                serverFailure.set(unexpected);
            }
        }

        private static void respond(Socket client, String type, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            String headers = "HTTP/1.1 200 OK\r\nContent-Type: " + type + "; charset=utf-8\r\n"
                    + "Content-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n";
            OutputStream output = client.getOutputStream();
            output.write(headers.getBytes(StandardCharsets.US_ASCII));
            output.write(bytes);
            output.flush();
        }

        @Override public void close() throws Exception {
            releaseProbe.countDown();
            server.close();
            responder.join(2000);
            prefs.edit().clear().commit();
            if (serverFailure.get() != null)
                throw new AssertionError("Loopback server failed", serverFailure.get());
        }
    }
}
