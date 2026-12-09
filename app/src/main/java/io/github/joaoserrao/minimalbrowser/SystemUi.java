package io.github.joaoserrao.minimalbrowser;

import android.app.Activity;
import android.view.Window;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** Keeps the Android system bars visible around the browser content. */
final class SystemUi {
    private SystemUi() { }

    static void hideBars(Activity activity) {
        // Browser chrome stays visible; legacy callers must not hide system bars.
        showBars(activity);
    }

    static void showBars(Activity activity) {
        Window window = activity.getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, true);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(window, window.getDecorView());
        controller.show(WindowInsetsCompat.Type.systemBars());
    }
}