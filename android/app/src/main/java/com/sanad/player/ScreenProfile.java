package com.sanad.player;

import android.app.Activity;
import android.content.res.Configuration;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;

/** What this screen can really show, and which video resolution suits it. */
final class ScreenProfile {
  static final int[] TIERS = {480, 720, 1080, 2160};
  private static int decoder = 0;

  String kind = "phone";          // tv, fold, tablet, phone
  int longPx, shortPx, uiShort;   // panel pixels; uiShort = what the app itself is drawn at (often 1080 on a 4K TV)
  int hz;
  boolean hdr;
  int decLines;                   // tallest video the hardware decoder handles
  int need;                       // picture lines needed to fill this screen sharply
  int tier;                       // the matching standard resolution

  @SuppressWarnings("deprecation")
  static ScreenProfile of(Activity a) {
    ScreenProfile s = new ScreenProfile();
    Display d = a.getWindowManager().getDefaultDisplay();
    DisplayMetrics m = new DisplayMetrics();
    d.getRealMetrics(m);
    s.uiShort = Math.min(m.widthPixels, m.heightPixels);
    s.shortPx = s.uiShort;
    s.longPx = Math.max(m.widthPixels, m.heightPixels);
    for (Display.Mode x : d.getSupportedModes()) {
      int l = Math.max(x.getPhysicalWidth(), x.getPhysicalHeight()), t = Math.min(x.getPhysicalWidth(), x.getPhysicalHeight());
      if ((long) l * t > (long) s.longPx * s.shortPx) { s.longPx = l; s.shortPx = t; }
    }
    s.hz = Math.round(d.getRefreshRate());
    Display.HdrCapabilities h = d.getHdrCapabilities();
    s.hdr = h != null && h.getSupportedHdrTypes().length > 0;
    Configuration k = a.getResources().getConfiguration();
    boolean open = FoldFit.isOpen(a);
    s.kind = isTv(k) ? "tv" : open ? "fold" : k.smallestScreenWidthDp >= 600 ? "tablet" : "phone";
    s.decLines = decoderLines();
    boolean cover = open && a.getSharedPreferences("player", Activity.MODE_PRIVATE).getInt("foldMode", 2) == 2;
    s.need = neededLines(s.longPx, s.shortPx, cover);
    s.tier = Math.min(tierFor(s.need), s.decLines);
    return s;
  }

  static boolean isTv(Configuration k) { return (k.uiMode & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION; }

  /** Lines of a 16:9 picture on this panel, whole picture visible or (cover) filling it edge to edge. */
  static int neededLines(int longPx, int shortPx, boolean cover) {
    int byWidth = longPx * 9 / 16;
    return cover ? Math.max(shortPx, byWidth) : Math.min(shortPx, byWidth);
  }

  /** The smallest standard resolution that looks sharp; up to 15% enlargement is invisible. */
  static int tierFor(int need) {
    for (int t : TIERS) if (t >= need * 0.85f) return t;
    return TIERS[TIERS.length - 1];
  }

  private static synchronized int decoderLines() {
    if (decoder > 0) return decoder;
    int best = 1080;
    try {
      for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
        if (c.isEncoder() || software(c)) continue;
        for (String t : c.getSupportedTypes()) {
          if (!t.equalsIgnoreCase("video/hevc") && !t.equalsIgnoreCase("video/avc")) continue;
          MediaCodecInfo.VideoCapabilities v = c.getCapabilitiesForType(t).getVideoCapabilities();
          if (v != null && v.isSizeSupported(3840, 2160)) best = 2160;
        }
      }
    } catch (RuntimeException e) { /* broken codec list on some boxes: stay at 1080 */ }
    return decoder = best;
  }

  private static boolean software(MediaCodecInfo c) {
    if (Build.VERSION.SDK_INT >= 29) return c.isSoftwareOnly();
    String n = c.getName().toLowerCase(java.util.Locale.ROOT);
    return n.startsWith("omx.google.") || n.startsWith("c2.android.");
  }

  /** The panel's sharpest mode at about the current refresh rate, or 0 when it is already in use. */
  @SuppressWarnings("deprecation")
  static int sharperMode(Activity a, int videoLines) {
    Display d = a.getWindowManager().getDefaultDisplay();
    Display.Mode now = d.getMode(), best = null;
    int cur = Math.min(now.getPhysicalWidth(), now.getPhysicalHeight());
    if (videoLines < cur * 1.2f) return 0;
    for (Display.Mode x : d.getSupportedModes()) {
      int t = Math.min(x.getPhysicalWidth(), x.getPhysicalHeight());
      if (t <= cur || t > 2160 || Math.abs(x.getRefreshRate() - now.getRefreshRate()) > 1f) continue;
      if (best == null || t > Math.min(best.getPhysicalWidth(), best.getPhysicalHeight())) best = x;
    }
    return best == null ? 0 : best.getModeId();
  }

  String label() { return tier >= 2160 ? "4K" : tier + "p"; }
}
