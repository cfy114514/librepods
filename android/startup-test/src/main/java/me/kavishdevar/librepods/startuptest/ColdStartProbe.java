package me.kavishdevar.librepods.startuptest;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Observe an unmodified APK from another process, including builds signed with the release key. */
public final class ColdStartProbe extends Instrumentation {
    private static final String BASE = "me.kavishdevar.librepods";
    private static final String ACTIVITY = BASE + ".presentation.activities.MainActivity";
    private final Semaphore changed = new Semaphore(0);
    private final Rect bounds = new Rect();
    private String target;
    private String locale;
    private boolean checkNavigation;
    private String title;
    private String readPolicy;
    private String policyDate;
    private long started;
    private long firstWindow = -1;
    private int attempts;

    @Override public void onCreate(Bundle arguments) {
        Bundle args = arguments == null ? Bundle.EMPTY : arguments;
        target = BASE + ("true".equals(args.getString("preview")) ? ".preview" : "");
        locale = args.getString("locale", "");
        checkNavigation = "true".equals(args.getString("navigate"));
        start();
    }

    // The separately installed APK can have different resource IDs on each build.
    @SuppressLint("DiscouragedApi")
    private String label(Resources resources, String name) {
        int id = resources.getIdentifier(name, "string", target);
        if (id == 0) throw new IllegalStateException("Missing string " + name);
        return resources.getString(id);
    }

    // This override applies only to a resources context for a standalone FOSS APK.
    @SuppressLint("AppBundleLocaleChanges")
    private void readLabels() throws Exception {
        // Only load the installed target's public resources, never its code or preferences.
        Context app = getContext().createPackageContext(target, 0);
        if (!locale.isEmpty()) {
            Configuration override = new Configuration();
            override.setLocale(Locale.forLanguageTag(locale));
            app = app.createConfigurationContext(override);
        }
        Resources resources = app.getResources();
        title = label(resources, "app_name");
        readPolicy = label(resources, "onboarding_read_privacy");
        policyDate = label(resources, "privacy_updated");
    }

    private boolean owns(CharSequence name) {
        return name != null && target.contentEquals(name);
    }

    private static boolean matches(CharSequence text, String label) {
        return text != null && label.contentEquals(text);
    }

    private static final class Screen {
        int nodes;
        boolean title;
        boolean policyDate;
        AccessibilityNodeInfo readButton;
    }

    private void visit(Screen screen, AccessibilityNodeInfo node, AccessibilityNodeInfo clickable, int depth) {
        if (node == null || depth > 20 || screen.nodes >= 160 || !owns(node.getPackageName())) return;
        screen.nodes++;
        node.getBoundsInScreen(bounds);
        if (!bounds.isEmpty() && node.isVisibleToUser()) {
            if (node.isClickable() && node.isEnabled()) clickable = node;
            if (matches(node.getText(), title)) screen.title = true;
            if (matches(node.getText(), policyDate)) screen.policyDate = true;
            if (matches(node.getText(), readPolicy) || matches(node.getContentDescription(), readPolicy)) {
                if (clickable != null) screen.readButton = clickable;
            }
        }
        for (int i = 0; i < node.getChildCount() && screen.nodes < 160; i++) {
            visit(screen, node.getChild(i), clickable, depth + 1);
        }
    }

    private Screen await(UiAutomation ui, boolean policy) throws InterruptedException {
        long deadline = SystemClock.uptimeMillis() + 32_000;
        do {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            AccessibilityNodeInfo root = ui.getRootInActiveWindow();
            attempts++;
            if (root != null && owns(root.getPackageName())) {
                if (firstWindow < 0) firstWindow = SystemClock.uptimeMillis() - started;
                Screen screen = new Screen();
                visit(screen, root, null, 0);
                if (policy ? screen.policyDate : screen.title && screen.readButton != null && !screen.policyDate) {
                    return screen;
                }
            }
            changed.tryAcquire(350, TimeUnit.MILLISECONDS);
            changed.drainPermits();
        } while (SystemClock.uptimeMillis() < deadline);
        throw new IllegalStateException(policy ? "Privacy page did not appear" : "Welcome action unavailable");
    }

    private Screen launch(UiAutomation ui, Bundle out) throws Exception {
        started = SystemClock.uptimeMillis();
        ParcelFileDescriptor result = ui.executeShellCommand("am start -W -n " + target + "/" + ACTIVITY);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ParcelFileDescriptor.AutoCloseInputStream(result), StandardCharsets.UTF_8))) {
            Screen welcome = await(ui, false);
            out.putLong("readyMs", SystemClock.uptimeMillis() - started);
            for (String line; (line = reader.readLine()) != null;) {
                String[] item = line.split(": ", 2);
                if (item.length == 2 && item[0].matches("TotalTime|LaunchState|Status|Activity")) {
                    out.putString(item[0], item[1]);
                }
            }
            if (!"COLD".equals(out.getString("LaunchState")) || !"ok".equals(out.getString("Status"))) {
                throw new IllegalStateException("Expected a cold launch");
            }
            return welcome;
        }
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        int status = Activity.RESULT_CANCELED;
        UiAutomation ui = null;
        try {
            readLabels();
            ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            ui.setOnAccessibilityEventListener(event -> {
                if (owns(event.getPackageName())) changed.release();
            });
            Screen welcome = launch(ui, out);
            if (checkNavigation) {
                if (!welcome.readButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    throw new IllegalStateException("Could not open the privacy page");
                }
                await(ui, true);
                if (!ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
                    throw new IllegalStateException("Back was not handled");
                }
                await(ui, false);
                out.putBoolean("returnedFromPolicy", true);
            }
            status = Activity.RESULT_OK;
        } catch (Exception | LinkageError error) {
            out.putString("error", error.toString());
        } finally {
            if (ui != null) ui.setOnAccessibilityEventListener(null);
            out.putLong("firstWindowMs", firstWindow);
            out.putInt("attempts", attempts);
            finish(status, out);
        }
    }
}
