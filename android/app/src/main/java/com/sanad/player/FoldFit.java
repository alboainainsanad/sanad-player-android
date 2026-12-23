package com.sanad.player;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.WindowManager;

/** Full-screen fit for foldables (Galaxy Z Fold, Pixel Fold…): detects the open inner screen and frees the window to use all of it. */
final class FoldFit {
  private FoldFit() {}

  /** The unfolded inner screen is large and nearly square (about 1.1–1.2 : 1). Phones, cover screens, tablets and TVs are not. */
  @SuppressWarnings("deprecation")
  static boolean isOpen(Context c) {
    Configuration k = c.getResources().getConfiguration();
    if ((k.uiMode & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION) return false;
    if (nearSquare(k.screenWidthDp, k.screenHeightDp)) return true;
    // the system may hand the app a cropped window: look at the physical screen too
    if (!(c instanceof Activity)) return false;
    DisplayMetrics m = new DisplayMetrics();
    ((Activity) c).getWindowManager().getDefaultDisplay().getRealMetrics(m);
    return m.density > 0 && nearSquare(m.widthPixels / m.density, m.heightPixels / m.density);
  }

  private static boolean nearSquare(float w, float h) {
    float a = Math.min(w, h), b = Math.max(w, h);
    return a >= 480 && b < a * 1.35f;
  }

  /** Draw under the camera cut-out, otherwise Android leaves a black strip beside it. */
  static void useWholeWindow(Activity a) {
    if (Build.VERSION.SDK_INT < 28) return;
    WindowManager.LayoutParams p = a.getWindow().getAttributes();
    p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
        ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    a.getWindow().setAttributes(p);
  }

  /** A forced landscape lock letterboxes the inner screen: follow the device while open, go back to landscape when folded. */
  static void orient(Activity a) {
    int want = isOpen(a) ? ActivityInfo.SCREEN_ORIENTATION_FULL_USER : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
    if (a.getRequestedOrientation() != want) a.setRequestedOrientation(want);
  }
}
