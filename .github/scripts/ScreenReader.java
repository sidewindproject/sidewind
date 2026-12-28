import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.app.UiAutomation;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeoutException;

/**
 * Tells Sidekick (sidekick.py) what is on the emulator's screen. It is not part of the app.
 *
 * <p>Android's own "uiautomator dump" starts a new process each time, waits until nothing has
 * changed for a whole second, and gives up on a screen that keeps changing. This does the same
 * through the same hidden classes, but keeps running: for each line with "read", it writes one
 * line of XML like uiautomator's. For "screenshot" and a file name it answers as soon as it has
 * the picture, and saves it afterwards; "finish" waits until all are saved. Sidekick builds it
 * and starts it as root with app_process, where Android lets hidden classes be used.</p>
 */
public final class ScreenReader {
    /** The screen counts as still once nothing has changed for this long. */
    private static final long STILL_MS = 400;
    /** A screen that never is, such as a playing video, is read anyway after this long. */
    private static final long LONGEST_WAIT_MS = 2500;

    /** Screenshots that aren't saved yet take 10 MB each. */
    private static final int MAX_UNSAVED = 3;

    private static boolean soundFailed = false;
    private static final Semaphore UNSAVED = new Semaphore(MAX_UNSAVED);
    private static final ExecutorService SAVER = Executors.newSingleThreadExecutor();

    private ScreenReader() { }

    public static void main(final String[] args) {
        // Android's accessibility classes need a main looper, so the work is done beside it
        Looper.prepareMainLooper();
        new Thread(() -> {
            int status = 0;
            try {
                answerRequests();
            } catch (final Exception e) {
                e.printStackTrace();
                status = 1;
            }
            System.exit(status);
        }, "Requests").start();
        Looper.loop();
    }

    private static void answerRequests() throws Exception {
        final PrintStream out = new PrintStream(System.out, false, "UTF-8");
        final UiAutomation automation = connect();
        out.println("ready");
        out.flush();

        final BufferedReader in = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String request;
        while ((request = in.readLine()) != null) {
            String answer;
            try {
                if (request.startsWith("screenshot ")) {
                    answer = screenshot(automation, request.substring("screenshot ".length()));
                } else if (request.equals("finish")) {
                    UNSAVED.acquire(MAX_UNSAVED);
                    UNSAVED.release(MAX_UNSAVED);
                    answer = "ok";
                } else {
                    answer = read(automation);
                }
            } catch (final RuntimeException e) {
                // e.g. a window that closed while it was being read: Sidekick asks again
                e.printStackTrace();
                answer = "<hierarchy/>";
            }
            out.println(answer);
            out.flush();
        }
    }

    private static UiAutomation connect() throws Exception {
        final HandlerThread thread = new HandlerThread("ScreenReader");
        thread.start();
        final Object connection = Class.forName("android.app.UiAutomationConnection")
                .getDeclaredConstructor().newInstance();
        final UiAutomation automation = UiAutomation.class
                .getDeclaredConstructor(Looper.class,
                        Class.forName("android.app.IUiAutomationConnection"))
                .newInstance(thread.getLooper(), connection);
        UiAutomation.class.getDeclaredMethod("connect").invoke(automation);

        final AccessibilityServiceInfo info = automation.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(info);
        return automation;
    }

    private static String screenshot(final UiAutomation automation, final String path)
            throws InterruptedException {
        final Bitmap picture = automation.takeScreenshot();
        if (picture == null) {
            return "failed";
        }
        UNSAVED.acquire();
        SAVER.execute(() -> {
            try (OutputStream file = new FileOutputStream(path)) {
                picture.compress(Bitmap.CompressFormat.PNG, 100, file);
            } catch (final IOException | RuntimeException e) {
                e.printStackTrace();
            } finally {
                picture.recycle();
                UNSAVED.release();
            }
        });
        return "ok";
    }

    private static String read(final UiAutomation automation) {
        try {
            automation.waitForIdle(STILL_MS, LONGEST_WAIT_MS);
        } catch (final TimeoutException e) {
            // still changing, so read it as it is now
        }
        automation.clearCache();
        final AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        final StringBuilder xml = new StringBuilder("<hierarchy");
        attribute(xml, "activity", topActivity());
        attribute(xml, "playing", String.valueOf(isPlaying()));
        xml.append('>');
        if (root != null) {
            final Rect screen = new Rect();
            root.getBoundsInScreen(screen);
            write(xml, root, screen);
        }
        return xml.append("</hierarchy>").toString();
    }

    /** The class name of the activity in front, or nothing if Android doesn't say. */
    private static String topActivity() {
        try {
            final Class<?> manager = Class.forName("android.app.ActivityTaskManager");
            final Object instance = manager.getDeclaredMethod("getInstance").invoke(null);
            final List<?> tasks = (List<?>) manager.getDeclaredMethod("getTasks", int.class)
                    .invoke(instance, 1);
            return ((ActivityManager.RunningTaskInfo) tasks.get(0)).topActivity.getClassName();
        } catch (final ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    /** Whether a video or music is playing, or false if Android doesn't say. */
    private static boolean isPlaying() {
        if (soundFailed) {
            return false;
        }
        try {
            return (Boolean) Class.forName("android.media.AudioSystem")
                    .getDeclaredMethod("isStreamActive", int.class, int.class)
                    .invoke(null, AudioManager.STREAM_MUSIC, 0);
        } catch (final ReflectiveOperationException | RuntimeException | LinkageError e) {
            e.printStackTrace(); // ends up in screen-reader.txt
            soundFailed = true;
            return false;
        }
    }

    private static void write(final StringBuilder xml, final AccessibilityNodeInfo node,
                              final Rect screen) {
        final Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (!bounds.intersect(screen)) {
            bounds.setEmpty();
        }
        xml.append("<node");
        attribute(xml, "class", node.getClassName());
        attribute(xml, "resource-id", node.getViewIdResourceName());
        attribute(xml, "text", node.getText());
        attribute(xml, "content-desc", node.getContentDescription());
        attribute(xml, "package", node.getPackageName());
        attribute(xml, "enabled", String.valueOf(node.isEnabled()));
        attribute(xml, "checked", String.valueOf(node.isChecked()));
        attribute(xml, "checkable", String.valueOf(node.isCheckable()));
        attribute(xml, "clickable", String.valueOf(node.isClickable()));
        attribute(xml, "long-clickable", String.valueOf(node.isLongClickable()));
        attribute(xml, "scrollable", String.valueOf(node.isScrollable()));
        attribute(xml, "bounds", "[" + bounds.left + "," + bounds.top + "]["
                + bounds.right + "," + bounds.bottom + "]");
        xml.append('>');
        for (int i = 0; i < node.getChildCount(); i++) {
            final AccessibilityNodeInfo child = node.getChild(i);
            if (child != null && child.isVisibleToUser()) {
                write(xml, child, screen);
            }
        }
        xml.append("</node>");
    }

    private static void attribute(final StringBuilder xml, final String name,
                                  final CharSequence value) {
        xml.append(' ').append(name).append("=\"");
        final String text = value == null ? "" : value.toString();
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '&': xml.append("&amp;"); break;
                case '<': xml.append("&lt;"); break;
                case '>': xml.append("&gt;"); break;
                case '"': xml.append("&quot;"); break;
                default:
                    // XML can't hold control characters or half an emoji, and a line break
                    // would end the answer
                    xml.append(c < ' ' || c == 0x7f || Character.isSurrogate(c) || c >= 0xfffe
                            ? ' ' : c);
            }
        }
        xml.append('"');
    }
}
