package com.simpletools.swiperefresh;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Build;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.View;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.Random;

/** User-authorized gesture timer; intentionally does not inspect or retrieve window contents. */
public class SwipeAccessibilityService extends AccessibilityService {
    private static WeakReference<SwipeAccessibilityService> live = new WeakReference<>(null);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private WindowManager windowManager;
    private View overlay;
    private TextView timerLabel;
    private WindowManager.LayoutParams overlayParams;
    private boolean dragging;
    private boolean connected;
    private boolean overlayFailed;
    private static final String TAG = "SwipeRefresh";

    private final Runnable countdownTick = new Runnable() {
        @Override public void run() {
            if (!connected || overlay == null) return;
            try {
                updateOverlayText();
                handler.postDelayed(this, 1000L);
            } catch (RuntimeException failure) {
                overlayFailed = true;
                recordFailure("Countdown overlay", failure);
                removeOverlay();
            }
        }
    };

    private final Runnable periodicSwipe = new Runnable() {
        @Override public void run() {
            if (!connected || !SwipePreferences.running(SwipeAccessibilityService.this)) return;
            try {
                if (screenIsUsable()) dispatchDownwardSwipe();
                else SwipePreferences.get(SwipeAccessibilityService.this).edit()
                    .putString(SwipePreferences.KEY_LAST_RESULT, "Skipped — screen is locked or off").apply();
            } catch (RuntimeException failure) {
                recordFailure("Gesture dispatch", failure);
                SwipePreferences.get(SwipeAccessibilityService.this).edit()
                    .putString(SwipePreferences.KEY_LAST_RESULT, "Gesture error — see Diagnostics").apply();
            } finally {
                if (connected && SwipePreferences.running(SwipeAccessibilityService.this))
                    schedule(nextRandomDelay());
            }
        }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        handler.removeCallbacksAndMessages(null);
        removeOverlay();
        connected = true;
        overlayFailed = false;
        live = new WeakReference<>(this);
        ServiceDiagnostics.connection(this, "Connected", true);
        if (SwipePreferences.running(this)) {
            long remain = SwipePreferences.get(this).getLong(SwipePreferences.KEY_NEXT_DUE_MS, 0L)
                - System.currentTimeMillis();
            long maximum = 8L * 60000L;
            schedule(remain > 1500L && remain <= maximum ? remain : 10000L);
        } else {
            updateOverlayVisibility();
        }
    }

    static boolean isReady() {
        SwipeAccessibilityService service = live.get();
        return service != null && service.connected;
    }

    static boolean startByUser() {
        SwipeAccessibilityService service = live.get();
        if (service == null || !service.connected) return false;
        // MainActivity and the accessibility service use the same main looper.
        // Apply the explicit START synchronously to avoid stale queued actions.
        service.overlayFailed = false;
        service.schedule(10000L);
        return true;
    }

    static void stopByUser() {
        SwipeAccessibilityService service = live.get();
        if (service != null) service.cancel();
    }

    static void syncOverlay() {
        SwipeAccessibilityService service = live.get();
        if (service != null && service.connected) service.handler.post(() -> {
            service.overlayFailed = false;
            service.updateOverlayVisibility();
        });
    }

    private void cancel() {
        handler.removeCallbacks(periodicSwipe);
        SwipePreferences.get(this).edit().remove(SwipePreferences.KEY_NEXT_DUE_MS).apply();
        updateOverlayVisibility();
    }

    /** New independent delay chosen uniformly from 6:00 to 8:00 inclusive. */
    private long nextRandomDelay() {
        return (360L + random.nextInt(121)) * 1000L;
    }

    private void schedule(long delayMs) {
        handler.removeCallbacks(periodicSwipe);
        if (!SwipePreferences.running(this)) { cancel(); return; }
        if (!connected) { removeOverlay(); return; }
        long delay = Math.max(1500L, delayMs);
        SwipePreferences.get(this).edit()
            .putLong(SwipePreferences.KEY_NEXT_DUE_MS, System.currentTimeMillis() + delay)
            .apply();
        handler.postDelayed(periodicSwipe, delay);
        updateOverlayVisibility();
    }

    private boolean screenIsUsable() {
        PowerManager p = (PowerManager)getSystemService(Context.POWER_SERVICE);
        if (p == null || !p.isInteractive()) return false;
        KeyguardManager k = (KeyguardManager)getSystemService(Context.KEYGUARD_SERVICE);
        return k == null || !k.isKeyguardLocked();
    }

    private void dispatchDownwardSwipe() {
        DisplayMetrics m = new DisplayMetrics();
        WindowManager wm = (WindowManager)getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;
        wm.getDefaultDisplay().getRealMetrics(m);
        if (m.widthPixels <= 0 || m.heightPixels <= 0) return;
        float x = m.widthPixels / 2f;
        Path path = new Path();
        path.moveTo(x, m.heightPixels * .20f);
        path.lineTo(x, m.heightPixels * .50f);
        GestureDescription gesture = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0L, 550L)).build();
        boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) {
                SwipePreferences.get(SwipeAccessibilityService.this).edit()
                    .putLong(SwipePreferences.KEY_LAST_SUCCESS, System.currentTimeMillis())
                    .putString(SwipePreferences.KEY_LAST_RESULT, "Swipe completed by Android").apply();
            }
            @Override public void onCancelled(GestureDescription d) {
                SwipePreferences.get(SwipeAccessibilityService.this).edit()
                    .putString(SwipePreferences.KEY_LAST_RESULT, "Gesture cancelled").apply();
            }
        }, handler);
        if (!accepted) SwipePreferences.get(this).edit()
            .putString(SwipePreferences.KEY_LAST_RESULT, "Android rejected gesture").apply();
    }

    private void updateOverlayVisibility() {
        if (!connected || overlayFailed || !SwipePreferences.running(this) ||
            SwipePreferences.get(this).getBoolean(SwipePreferences.KEY_OVERLAY_HIDDEN, false)) {
            removeOverlay();
            return;
        }
        try {
            if (overlay == null) createOverlay();
            updateOverlayText();
        } catch (RuntimeException failure) {
            overlayFailed = true;
            recordFailure("Create or update overlay", failure);
            removeOverlay();
        }
    }

    private int dp(int n) { return (int)(getResources().getDisplayMetrics().density*n+.5f); }

    private void createOverlay() {
        windowManager = (WindowManager)getSystemService(Context.WINDOW_SERVICE);
        if (windowManager == null) return;
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(12), dp(6), dp(7), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(28,49,100));
        bg.setCornerRadius(dp(20));
        pill.setBackground(bg);
        pill.setElevation(dp(5));

        timerLabel = new TextView(this);
        timerLabel.setTextColor(Color.WHITE);
        timerLabel.setTextSize(13);
        timerLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        timerLabel.setText("↓ 00:05");
        pill.addView(timerLabel);
        View.OnClickListener openControls = v -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try {
                startActivity(intent);
            } catch (RuntimeException failure) {
                recordFailure("Open timer controls", failure);
            }
        };
        timerLabel.setOnClickListener(openControls);
        pill.setOnClickListener(openControls);
        View.OnTouchListener dragListener = createDragListener();
        timerLabel.setOnTouchListener(dragListener);
        pill.setOnTouchListener(dragListener);
        TextView hide = new TextView(this);
        hide.setText("  ×");
        hide.setTextSize(21);
        hide.setTextColor(Color.WHITE);
        hide.setPadding(dp(8), dp(2), dp(3), dp(2));
        pill.addView(hide);
        hide.setOnClickListener(v -> {
            SwipePreferences.get(this).edit().putBoolean(SwipePreferences.KEY_OVERLAY_HIDDEN, true).apply();
            removeOverlay();
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0);
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        pill.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        Rect bounds = movementBounds(pill.getMeasuredWidth(), pill.getMeasuredHeight());
        lp.x = positionX(bounds);
        lp.y = positionY(bounds);
        try {
            windowManager.addView(pill, lp);
            overlay = pill;
            overlayParams = lp;
            pill.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if ((r-l != or-ol || b-t != ob-ot) && !dragging) {
                    handler.post(() -> { if (overlay == pill && !dragging) restoreOverlayPosition(); });
                }
            });
            handler.removeCallbacks(countdownTick);
            handler.post(countdownTick);
        } catch (RuntimeException e) {
            overlayFailed = true;
            overlay = null;
            timerLabel = null;
            recordFailure("Attach floating timer", e);
        }
    }

    // Coordinates use the full display origin; bounds exclude system bars/cutouts.
    private Rect movementBounds(int width, int height) {
        DisplayMetrics m = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(m);
        int left = 0, top = 0, right = m.widthPixels, bottom = m.heightPixels;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = windowManager.getMaximumWindowMetrics();
            android.graphics.Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            left = insets.left; top = insets.top;
            right = metrics.getBounds().width() - insets.right;
            bottom = metrics.getBounds().height() - insets.bottom;
        } else if (overlay != null && overlay.getRootWindowInsets() != null) {
            WindowInsets insets = overlay.getRootWindowInsets();
            left = insets.getStableInsetLeft(); top = insets.getStableInsetTop();
            right -= insets.getStableInsetRight(); bottom -= insets.getStableInsetBottom();
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                android.view.DisplayCutout cutout = insets.getDisplayCutout();
                left = Math.max(left, cutout.getSafeInsetLeft());
                top = Math.max(top, cutout.getSafeInsetTop());
                right = Math.min(right, m.widthPixels - cutout.getSafeInsetRight());
                bottom = Math.min(bottom, m.heightPixels - cutout.getSafeInsetBottom());
            }
        }
        return new Rect(left, top, Math.max(left, right - width), Math.max(top, bottom - height));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int fromFraction(float fraction, int min, int max) {
        return clamp(min + Math.round(Math.max(0f, Math.min(1f, fraction)) * (max-min)), min, max);
    }

    private static float toFraction(int value, int min, int max) {
        return max == min ? 0f : (clamp(value, min, max) - min) / (float)(max-min);
    }

    private int positionX(Rect bounds) {
        return SwipePreferences.get(this).contains(SwipePreferences.KEY_OVERLAY_X)
            ? fromFraction(SwipePreferences.get(this).getFloat(SwipePreferences.KEY_OVERLAY_X, 1f), bounds.left, bounds.right)
            : clamp(bounds.right - dp(10), bounds.left, bounds.right);
    }

    private int positionY(Rect bounds) {
        return SwipePreferences.get(this).contains(SwipePreferences.KEY_OVERLAY_Y)
            ? fromFraction(SwipePreferences.get(this).getFloat(SwipePreferences.KEY_OVERLAY_Y, 0f), bounds.top, bounds.bottom)
            : clamp(dp(58), bounds.top, bounds.bottom);
    }

    private void moveOverlay(int x, int y) {
        if (overlay == null || overlayParams == null || windowManager == null) return;
        Rect bounds = movementBounds(overlay.getWidth(), overlay.getHeight());
        int nx = clamp(x, bounds.left, bounds.right), ny = clamp(y, bounds.top, bounds.bottom);
        if (nx == overlayParams.x && ny == overlayParams.y) return;
        overlayParams.x = nx; overlayParams.y = ny;
        try {
            windowManager.updateViewLayout(overlay, overlayParams);
        } catch (RuntimeException failure) {
            recordFailure("Move floating timer", failure);
            overlayFailed = true;
            removeOverlay();
        }
    }

    private void restoreOverlayPosition() {
        if (overlay == null || overlayParams == null || dragging) return;
        try {
            Rect bounds = movementBounds(overlay.getWidth(), overlay.getHeight());
            moveOverlay(positionX(bounds), positionY(bounds));
        } catch (RuntimeException failure) {
            recordFailure("Restore floating timer position", failure);
        }
    }

    private void saveOverlayPosition() {
        if (overlay == null || overlayParams == null) return;
        Rect b = movementBounds(overlay.getWidth(), overlay.getHeight());
        SwipePreferences.get(this).edit()
            .putFloat(SwipePreferences.KEY_OVERLAY_X, toFraction(overlayParams.x, b.left, b.right))
            .putFloat(SwipePreferences.KEY_OVERLAY_Y, toFraction(overlayParams.y, b.top, b.bottom))
            .apply();
    }

    private View.OnTouchListener createDragListener() {
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        return new View.OnTouchListener() {
            float startX, startY;
            int initialX, initialY;
            boolean moved, cancelled;
            @Override public boolean onTouch(View v, MotionEvent event) {
                if (overlayParams == null) return false;
                try {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            startX = event.getRawX(); startY = event.getRawY();
                            initialX = overlayParams.x; initialY = overlayParams.y;
                            moved = false; cancelled = false; dragging = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            if (cancelled) return true;
                            float dx = event.getRawX() - startX, dy = event.getRawY() - startY;
                            if (!moved && dx*dx + dy*dy > (float)slop*slop) {
                                moved = true; dragging = true;
                            }
                            if (moved) moveOverlay(initialX + Math.round(dx), initialY + Math.round(dy));
                            return true;
                        case MotionEvent.ACTION_POINTER_DOWN:
                            if (moved) saveOverlayPosition();
                            cancelled = true; dragging = false;
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (moved && !cancelled) saveOverlayPosition();
                            dragging = false;
                            if (!moved && !cancelled) v.performClick();
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                            if (moved && !cancelled) saveOverlayPosition();
                            dragging = false; cancelled = true;
                            return true;
                        default: return true;
                    }
                } catch (RuntimeException failure) {
                    dragging = false; cancelled = true;
                    recordFailure("Floating timer touch", failure);
                    return true;
                }
            }
        };
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        dragging = false;
        handler.post(this::restoreOverlayPosition);
    }

    private void updateOverlayText() {
        if (overlay == null || timerLabel == null) return;
        long when = SwipePreferences.get(this).getLong(SwipePreferences.KEY_NEXT_DUE_MS, 0L);
        long seconds = Math.max(0, (when - System.currentTimeMillis() + 999L) / 1000L);
        timerLabel.setText(String.format(Locale.getDefault(), "↓ %02d:%02d", seconds/60L, seconds%60L));
    }

    private void removeOverlay() {
        handler.removeCallbacks(countdownTick);
        if (overlay != null && windowManager != null) {
            try { windowManager.removeView(overlay); } catch (RuntimeException ignored) { }
        }
        overlay = null;
        overlayParams = null;
        timerLabel = null;
        dragging = false;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() {
        ServiceDiagnostics.event(this, "Interrupted by Android");
    }

    private void recordFailure(String operation, RuntimeException failure) {
        Log.w(TAG, operation, failure);
        ServiceDiagnostics.failure(this, operation, failure);
    }

    private void disconnect(String reason) {
        connected = false;
        handler.removeCallbacksAndMessages(null);
        removeOverlay();
        if (live.get() == this) live = new WeakReference<>(null);
        ServiceDiagnostics.connection(this, reason, false);
    }

    @Override public boolean onUnbind(Intent intent) {
        disconnect("Unbound by Android");
        return super.onUnbind(intent);
    }
    @Override public void onDestroy() {
        disconnect("Service destroyed");
        super.onDestroy();
    }
}
