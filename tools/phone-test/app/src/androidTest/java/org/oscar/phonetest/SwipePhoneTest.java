package org.oscar.phonetest;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Turns the installed Oscar AI Keyboard on, and swipes words over its keys like a finger does. Swipes Hindi on a phone
 * that is in Hindi, else English. The results are in the log, tag PHONETEST, with pictures in /sdcard/Download.
 */
@RunWith(AndroidJUnit4.class)
public class SwipePhoneTest {
    private static final String KEYBOARD = "com.oscar.aikeyboard";
    private static final String IME = "com.oscar.aikeyboard/org.oscar.kb.latin.LatinIME";
    private static final int ROUNDS = 3;
    /** Each word as its keys, and as it should be typed. Letters behind a long press are swiped on their key. */
    private static final String[][] ENGLISH = {
            {"hello", "hello"}, {"keyboard", "keyboard"}, {"thanks", "thanks"}, {"tomorrow", "tomorrow"},
            {"school", "school"}, {"teacher", "teacher"}, {"morning", "morning"}, {"please", "please"},
            {"important", "important"}, {"family", "family"}, {"india", "India"}, {"water", "water"},
            {"question", "question"}, {"because", "because"}, {"language", "language"}};
    private static final String[][] HINDI = {
            {"पानी", "पानी"}, {"नमस्ते", "नमस्ते"}, {"कितना", "कितना"}, {"बारत", "भारत"}, {"परिवार", "परिवार"},
            {"गर", "घर"}, {"दोस्त", "दोस्त"}, {"समय", "समय"}, {"सकूल", "स्कूल"}, {"जीवन", "जीवन"}, {"काम", "काम"},
            {"दिन", "दिन"}, {"बचचे", "बच्चे"}, {"सरकार", "सरकार"}, {"लोग", "लोग"}};
    private static final String[] ENGLISH_ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[] HINDI_ROWS = {"ौैाीूबहगदजड", "ोे्िुपरकतचट", "ॉंमनवलसय"};

    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final UiAutomation automation = instrumentation.getUiAutomation();
    private final Random random = new Random(4);

    @Test
    public void swipes() throws Exception {
        boolean hindi = Locale.getDefault().getLanguage().equals("hi");
        String[][] words = hindi ? HINDI : ENGLISH;
        log("PHONE " + Build.MANUFACTURER + " " + Build.MODEL + " Android " + Build.VERSION.RELEASE + " "
                + Locale.getDefault() + " " + shell("cat /proc/meminfo").split("\n")[0]);
        AccessibilityServiceInfo info = automation.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(info);
        log("IME " + shell("ime enable " + IME).trim() + " / " + shell("ime set " + IME).trim());

        instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), TextActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        TextActivity screen = TextActivity.current;
        Map<Character, Rect> keys = findKeys(screen, hindi ? HINDI_ROWS : ENGLISH_ROWS);

        // Without this, nobody knows if a swipe failed or the finger never reached the keyboard
        String typedKeys = hindi ? "पानी" : "hello";
        for (char letter : typedKeys.toCharArray()) {
            Rect key = keys.get(letter);
            long down = SystemClock.uptimeMillis();
            touch(down, MotionEvent.ACTION_DOWN, key.exactCenterX(), key.exactCenterY());
            SystemClock.sleep(60);
            touch(down, MotionEvent.ACTION_UP, key.exactCenterX(), key.exactCenterY());
            SystemClock.sleep(250);
        }
        SystemClock.sleep(1000);
        log("TAPS " + typedKeys + " -> " + screen.text);
        assertTrue("Tapping " + typedKeys + " typed \"" + screen.text + "\"", screen.text.equalsIgnoreCase(typedKeys));

        logMemory("start");
        int right = 0;
        List<Long> times = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            for (String[] word : words) {
                instrumentation.runOnMainSync(() -> screen.box.setText(""));
                SystemClock.sleep(350);
                screen.text = "";
                long lifted = swipe(keys, word[0]);
                while (screen.text.isEmpty() && SystemClock.uptimeMillis() < lifted + 6000) SystemClock.sleep(4);
                long time = screen.changedAt - lifted;
                SystemClock.sleep(250);
                String typed = screen.text.trim();
                if (!typed.isEmpty()) times.add(time);
                if (typed.equalsIgnoreCase(word[1])) right++;
                log("SWIPE " + word[1] + " -> " + (typed.isEmpty() ? "nothing" : typed + " " + time + " ms"));
                if (round == 0 && word == words[2]) picture("word");
            }
        }
        logMemory("end");
        Collections.sort(times);
        int all = ROUNDS * words.length;
        String speed = times.isEmpty() ? "" : ", lifting the finger to text: middle " + times.get(times.size() / 2)
                + " ms, slowest " + times.get(times.size() - 1) + " ms";
        String result = (hindi ? "Hindi" : "English") + " right " + right + " of " + all + ", typed " + times.size() + speed;
        log("RESULT " + result);
        for (String line : shell("logcat -d -s SwipeTyping:V AndroidRuntime:E").split("\n")) log("LOG " + line);
        // The words and the swipes are easy, so most must be right. Some differ by chance: the swipes are a bit off.
        assertTrue(result, right * 10 >= all * 7);
    }

    /** Where the letters are on the screen. */
    private Map<Character, Rect> findKeys(TextActivity screen, String[] rows) throws Exception {
        List<Rect> places = new ArrayList<>();
        List<String> names = new ArrayList<>();
        AccessibilityNodeInfo root = null;
        for (int i = 0; i < 40 && places.isEmpty(); i++) {
            instrumentation.runOnMainSync(screen::showKeyboard);
            SystemClock.sleep(500);
            root = keyboardWindow();
            collectKeys(root, places, names);
        }
        picture("keyboard");
        assertNotNull("The keyboard did not open", root);
        assertTrue("The keyboard has no keys", !places.isEmpty());
        log("KEYS " + places.size() + " " + names + " from " + places.get(0) + " to " + places.get(places.size() - 1));
        Map<Character, Rect> keys = new LinkedHashMap<>();
        for (int i = 0; i < places.size(); i++) {
            String name = names.get(i);
            if (name.length() == 1 && Character.isLetter(name.charAt(0)))
                keys.putIfAbsent(name.toLowerCase(Locale.ROOT).charAt(0), places.get(i));
        }
        if (keys.size() >= 26) return keys;

        // Not all keys say their letter: go by their places. The third row starts with shift.
        keys.clear();
        TreeMap<Integer, List<Rect>> lines = new TreeMap<>();
        for (Rect place : places) lines.computeIfAbsent(place.centerY() / 8, k -> new ArrayList<>()).add(place);
        List<List<Rect>> letterLines = new ArrayList<>(lines.values());
        letterLines.removeIf(line -> line.size() < 7);
        assertTrue("Only " + letterLines.size() + " rows of keys", letterLines.size() >= 3);
        for (int row = 0; row < 3; row++) {
            List<Rect> line = letterLines.get(row);
            line.sort(Comparator.comparingInt(place -> place.left));
            for (int i = 0; i < rows[row].length(); i++) keys.put(rows[row].charAt(i), line.get(i + (row == 2 ? 1 : 0)));
        }
        return keys;
    }

    private AccessibilityNodeInfo keyboardWindow() {
        for (AccessibilityWindowInfo window : automation.getWindows())
            if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return window.getRoot();
        return null;
    }

    private void collectKeys(AccessibilityNodeInfo node, List<Rect> places, List<String> names) {
        if (node == null) return;
        String type = String.valueOf(node.getClassName());
        if (type.endsWith(".Key") || type.contains("Key$")) {
            Rect place = new Rect();
            node.getBoundsInScreen(place);
            // Until something is touched, the keyboard gives places inside itself in place of those on the screen
            Rect keyboard = new Rect();
            if (node.getParent() != null) node.getParent().getBoundsInScreen(keyboard);
            if (place.top < keyboard.top) place.offset(keyboard.left, keyboard.top);
            if (place.width() > 0) {
                places.add(place);
                names.add(String.valueOf(node.getContentDescription()));
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) collectKeys(node.getChild(i), places, names);
    }

    /** Swipes over the keys, a bit off their middles, slower near each. Returns when the finger was lifted. */
    private long swipe(Map<Character, Rect> keys, String word) {
        List<float[]> points = new ArrayList<>();
        char last = 0;
        for (char letter : word.toCharArray()) {
            if (letter == last) continue;
            last = letter;
            Rect key = keys.get(letter);
            assertNotNull("No key " + letter, key);
            points.add(new float[]{
                    key.exactCenterX() + (float) random.nextGaussian() * .12f * key.width(),
                    key.exactCenterY() + (float) random.nextGaussian() * .1f * key.height()});
        }
        float keyWidth = keys.values().iterator().next().width();
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, points.get(0)[0], points.get(0)[1]);
        for (int i = 1; i < points.size(); i++) {
            float[] from = points.get(i - 1), to = points.get(i);
            int steps = Math.max(4, (int) (Math.hypot(to[0] - from[0], to[1] - from[1]) / keyWidth * 4) + 3);
            for (int step = 1; step <= steps; step++) {
                float part = (float) (1 - Math.cos(Math.PI * step / steps)) / 2;
                SystemClock.sleep(12);
                touch(down, MotionEvent.ACTION_MOVE, from[0] + (to[0] - from[0]) * part, from[1] + (to[1] - from[1]) * part);
            }
        }
        SystemClock.sleep(12);
        long up = SystemClock.uptimeMillis();
        float[] end = points.get(points.size() - 1);
        touch(down, MotionEvent.ACTION_UP, end[0], end[1]);
        return up;
    }

    private void touch(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 1f, 1f, 0, 1f, 1f, 0, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        automation.injectInputEvent(event, false);
        event.recycle();
    }

    private void logMemory(String when) throws Exception {
        for (String line : shell("dumpsys meminfo " + KEYBOARD).split("\n"))
            if (line.contains("TOTAL PSS") || line.matches("\\s*(TOTAL|Java Heap:|Native Heap:)\\s.*"))
                log("MEMORY " + when + " " + line.trim().replaceAll("\\s+", " "));
    }

    private void picture(String name) throws Exception {
        shell("screencap -p /sdcard/Download/" + name + ".png");
    }

    private String shell(String command) throws Exception {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void log(String text) {
        Log.i("PHONETEST", text);
    }
}
