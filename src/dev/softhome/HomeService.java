package dev.softhome;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * Makes the Home button mean Soft Home. Fire OS always opens Amazon's home screen, so this follows
 * the system log, and when that happens puts Soft Home on top: first as an overlay, which is there at
 * once, then as a real activity under it, which Android only allows five seconds after the button. Then
 * the overlay goes.
 */
public class HomeService extends Service {
    /** Lines this soon after we start reading the log are from before. */
    private static final long HISTORY = 1500;
    static HomeService live;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Watch watch = new Watch();
    private Store store;
    private HomeView overlay;
    private boolean shown;
    private boolean starting;                 // the stick has just been switched on
    private String front = "";
    private long lastHome;
    private volatile boolean running;
    private volatile Process proc;

    private final Runnable launch = new Runnable() {
        @Override
        public void run() {
            startActivity(new Intent(HomeService.this, HomeActivity.class).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        }
    };
    private final Runnable hide = new Runnable() {
        @Override
        public void run() {
            hide();
        }
    };
    private final Runnable remove = new Runnable() {
        @Override
        public void run() {
            remove();
        }
    };
    private final Runnable rest = new Runnable() {
        @Override
        public void run() {
            rest();
        }
    };
    /**
     * Once the log has said what is in front. After switching on, that is anything but an app someone
     * chose. After Android restarts us, Amazon's screen in front means a Home press was missed.
     */
    private final Runnable begin = new Runnable() {
        @Override
        public void run() {
            if (starting ? !watching() : Watch.amazonHome(front)) home();
            starting = false;
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        live = this;
        running = true;
        store = Store.get(this);
        startForeground(1, new Notification.Builder(this).setSmallIcon(getApplicationInfo().icon).setContentTitle("Soft Home")
                .setContentText("Keeps the Home button on Soft Home").setPriority(Notification.PRIORITY_MIN).build());
        Thread t = new Thread("home-watch") {
            @Override
            public void run() {
                follow();
            }
        };
        t.setDaemon(true);
        t.start();
        main.postDelayed(begin, HISTORY + 100);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && intent.getBooleanExtra("open", false)) starting = true;
        if (intent != null && intent.hasExtra("save")) store.ui.share(intent.getStringExtra("save"));       // from the browser
        return START_STICKY;
    }

    /** True when an app is open that someone chose, rather than one of Amazon's own screens. */
    private boolean watching() {
        int slash = front.indexOf('/');
        return slash > 0 && !Rules.system(front.substring(0, slash));
    }

    private void follow() {
        while (running) {
            long began = SystemClock.elapsedRealtime();
            try {
                proc = new ProcessBuilder("logcat", "-v", "brief", "-b", "events", "-b", "system", "am_resume_activity:I",
                        "am_restart_activity:I", "am_new_intent:I", "ActivityManager:I", "*:S").redirectErrorStream(true).start();
                BufferedReader in = new BufferedReader(new InputStreamReader(proc.getInputStream()));
                String l;
                while (running && (l = in.readLine()) != null) {
                    final int what = watch.line(l);
                    final String who = watch.front;
                    final boolean old = SystemClock.elapsedRealtime() - began < HISTORY;
                    if (what == Watch.HOME || what == Watch.FRONT) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (old) front = what == Watch.HOME ? Watch.AMAZON + "/HomeActivity" : who;
                                else if (what == Watch.HOME) home();
                                else front(who);
                            }
                        });
                    }
                }
            } catch (IOException e) {
                Log.w("SoftHome", "log watch", e);
            } finally {
                if (proc != null) proc.destroy();
            }
            SystemClock.sleep(500);
        }
    }

    void home() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastHome > 1500) {          // one press shows up in the log a few times
            store.ui.goHome();
            store.look();
        }
        lastHome = now;
        starting = false;
        show();
    }

    /** An activity has come to the front. */
    void front(String component) {
        front = component;
        if (Watch.amazonHome(component)) {
            home();
            return;
        }
        if (component.startsWith("com.android.systemui/")) return;
        boolean us = component.startsWith(getPackageName() + "/") && !component.contains("BrowserActivity");      // that needs our memory
        if (us) store.calm();
        else main.removeCallbacks(launch);
        store.arrived(component.substring(0, component.indexOf('/')));
        main.removeCallbacks(rest);
        if (!us) main.postDelayed(rest, 4000);
        main.removeCallbacks(hide);
        main.postDelayed(hide, 350);          // time for its first frame
    }

    /**
     * Another app is in front, and needs the memory. Letting go of the pictures isn't enough: the graphics driver
     * keeps theirs, 8 MB for each background, for as long as there is something to draw with. So that is closed
     * too, in the way Android does it for apps in the background. A service like this one is never asked to.
     */
    private void rest() {
        store.rest();
        Runtime.getRuntime().gc();                           // nothing here would start one while we do nothing
        if (shown || HomeActivity.visible) return;
        try {
            Class<?> windows = Class.forName("android.view.WindowManagerGlobal");
            windows.getMethod("trimMemory", int.class).invoke(windows.getMethod("getInstance").invoke(null), TRIM_MEMORY_COMPLETE);
        } catch (Exception e) {
            Log.w("SoftHome", "graphics memory", e);
        }
    }

    private void show() {
        main.removeCallbacks(rest);
        main.removeCallbacks(remove);
        main.removeCallbacks(hide);
        main.postDelayed(hide, 7000);         // never stay up for good
        store.covered = true;
        if (!shown) {
            try {
                if (overlay == null) overlay = new HomeView(this, true);
                WindowManager.LayoutParams full = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.OPAQUE);
                full.setTitle("SoftHomeOverlay");         // its name in "dumpsys SurfaceFlinger --latency"
                ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(overlay, full);
                shown = true;
                Log.i("SoftHome", "overlay up");
            } catch (RuntimeException e) {
                Log.w("SoftHome", "no overlay", e);
                store.covered = false;
            }
        }
        store.redraw();
        main.removeCallbacks(launch);
        main.postDelayed(launch, 300);
    }

    /** Lets whatever is underneath draw itself, then takes the overlay away. */
    private void hide() {
        main.removeCallbacks(hide);
        store.covered = false;
        store.redraw();
        main.removeCallbacks(remove);
        main.postDelayed(remove, 80);
    }

    private void remove() {
        if (!shown) return;
        shown = false;
        Log.i("SoftHome", "overlay gone");
        try {
            ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(overlay);
        } catch (RuntimeException e) {
            Log.w("SoftHome", "overlay", e);
        }
    }

    /** Someone opened an app from Soft Home, so don't come up over it. */
    void picked() {
        main.removeCallbacks(launch);
    }

    /** Someone asked for Fire TV settings or Amazon's own home screen. Leave those alone until Home. */
    void visit() {
        watch.visit();
    }

    @Override
    public void onTrimMemory(int level) {
        if (level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_CRITICAL && !front.startsWith(getPackageName())) rest();
    }

    @Override
    public void onDestroy() {
        running = false;
        live = null;
        main.removeCallbacksAndMessages(null);
        store.covered = false;
        remove();
        if (proc != null) proc.destroy();
    }
}
