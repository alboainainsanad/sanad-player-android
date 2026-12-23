package com.sanad.player;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Finds black bars that are part of the film itself (cinema-wide films stored in a 16:9 file). */
final class BlackBars {
  static final int W = 48, H = 200;
  private float seen = -1f;
  private int samples = 0;

  void reset() { seen = -1f; samples = 0; }

  /** Bar height on each side as a fraction of the frame; 0 until several frames agree. */
  float fraction() { return samples >= 3 && seen >= 0.03f ? seen : 0f; }

  void add(Bitmap b) {
    int[] px = new int[W * H];
    b.getPixels(px, 0, W, 0, 0, W, H);
    add(px);
  }

  /** The smallest bar ever seen wins, so a dark scene can never crop real picture for long. */
  void add(int[] px) {
    int top = 0, bot = 0, bright = 0;
    while (top < H / 2 && black(px, top)) top++;
    while (bot < H / 2 && black(px, H - 1 - bot)) bot++;
    for (int y = H / 4; y < H * 3 / 4; y++) if (!black(px, y)) bright++;
    if (bright < H * 2 / 5) return;          // fade or night scene: says nothing about bars
    float f = Math.min(top, bot) / (float) H;
    if (Math.abs(top - bot) > H / 20) f = Math.min(f, 0.02f);
    if (f > 0.22f) return;
    seen = seen < 0 ? f : Math.min(seen, f);
    samples++;
  }

  private static boolean black(int[] px, int y) {
    int lit = 0;
    for (int x = 0; x < W; x++) {
      int c = px[y * W + x];
      if (Math.max(Color.red(c), Math.max(Color.green(c), Color.blue(c))) > 26) lit++;
    }
    return lit <= 1;
  }
}
