package app.keymic;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

/** An app that targets Android 15 (SDK 35) is drawn edge to edge: under the status bar, the gesture bar and
 *  the camera cutout, so a web page's top buttons slide under the clock. Wrap the content view once and its
 *  padding follows the system bars, cutout and keyboard on every Android version. */
public final class EdgeInsets {
    private EdgeInsets() { }

    /** Return a frame holding `content`, padded by the insets, painted `bg` behind the bars. Use as setContentView(...). */
    public static FrameLayout wrap(Activity a, View content, int bg) {
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(bg);
        root.addView(content, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            }
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        return root;
    }
}
