package com.sanad.player;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionError;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.List;

/** Android Auto: browse the live channels on the car screen and listen to them. Sound only — the picture is never decoded here. */
@OptIn(markerClass = UnstableApi.class)
public class CarService extends MediaLibraryService {
  private static final String ROOT = "root", FAV = "fav", REC = "rec", CATS = "cats", SEC = "sec:", GRP = "grp:", FIND = "find", HINT = "hint";
  private static CarService inst;

  private ExoPlayer player;
  private MediaLibrarySession session;
  private CarCatalog cat = new CarCatalog();
  private final Handler ui = new Handler(Looper.getMainLooper());
  private int retries = 0;
  private final Runnable retry = () -> { if (player != null) { player.seekToDefaultPosition(); player.prepare(); } };

  /** The phone player is starting: most subscriptions allow one connection only. Main thread. */
  static void yieldToPhone() { if (inst != null && inst.player != null) { inst.ui.removeCallbacks(inst.retry); inst.player.stop(); } }

  /** The app saved a new channel list. Main thread. */
  static void catalogChanged() {
    if (inst == null || inst.session == null) return;
    inst.cat = CarCatalog.load(inst);
    for (String id : new String[] {FAV, REC, CATS}) inst.session.notifyChildrenChanged(id, inst.children(id).size(), null);
  }

  @Override public void onCreate() {
    super.onCreate();
    inst = this;
    cat = CarCatalog.load(this);
    DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
        .setUserAgent("Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36")
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15000)
        .setReadTimeoutMs(20000);
    player = new ExoPlayer.Builder(this, new DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true))
        .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, http), new DefaultExtractorsFactory()))
        .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setMaxSeekToPreviousPositionMs(Long.MAX_VALUE)   // "previous" always means the previous channel
        .build();
    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
    player.setRepeatMode(Player.REPEAT_MODE_ONE);         // a dropped live stream reconnects instead of jumping to the next channel
    player.addListener(new Player.Listener() {
      @Override public void onIsPlayingChanged(boolean playing) { if (playing) retries = 0; }
      @Override public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return;
        retries = 0;
        ui.removeCallbacks(retry);
        if (player.getPlaybackState() == Player.STATE_IDLE && player.getMediaItemCount() > 0 && player.getPlayWhenReady()) player.prepare();
      }
      @Override public void onPlayerError(@NonNull PlaybackException e) {
        if (retries++ < 5 && player.getPlayWhenReady()) { ui.removeCallbacks(retry); ui.postDelayed(retry, 1500L * retries); }
      }
    });
    PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    session = new MediaLibrarySession.Builder(this, player, new Library()).setSessionActivity(open).build();
  }

  @Nullable @Override public MediaLibrarySession onGetSession(@NonNull MediaSession.ControllerInfo c) { return session; }

  @Override public void onDestroy() {
    ui.removeCallbacksAndMessages(null);
    inst = null;
    if (session != null) { session.release(); session = null; }
    if (player != null) { player.release(); player = null; }
    super.onDestroy();
  }

  // ---------------- browse tree ----------------
  private static MediaItem folder(String id, String title) {
    return new MediaItem.Builder().setMediaId(id).setMediaMetadata(new MediaMetadata.Builder().setTitle(title)
        .setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS).build()).build();
  }

  /** mediaId = "<list>|<channel>", so the next / previous buttons walk through the list the viewer picked from. */
  private static MediaItem entry(String list, CarCatalog.Channel c) {
    MediaMetadata.Builder m = new MediaMetadata.Builder().setTitle(c.name).setArtist(c.group)
        .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION);
    if (c.logo.startsWith("http")) m.setArtworkUri(Uri.parse(c.logo));
    return new MediaItem.Builder().setMediaId(list + "|" + c.id).setMediaMetadata(m.build()).build();
  }

  private static MediaItem playable(String list, CarCatalog.Channel c) {
    MediaItem.Builder b = entry(list, c).buildUpon().setUri(c.url);
    if (c.url.toLowerCase(java.util.Locale.ROOT).contains(".m3u8")) b.setMimeType(MimeTypes.APPLICATION_M3U8);
    return b.build();
  }

  private static int num(String s, int from) { try { return Integer.parseInt(s.substring(from)); } catch (RuntimeException e) { return -1; } }

  private List<CarCatalog.Channel> channels(String list) {
    if (list.equals(FAV)) return cat.favs;
    if (list.equals(REC)) return cat.recents;
    int g = list.startsWith(GRP) ? num(list, GRP.length()) : -1;
    return g >= 0 && g < cat.groups.size() ? cat.groups.get(g).items : new ArrayList<>();
  }

  private List<MediaItem> children(String id) {
    List<MediaItem> r = new ArrayList<>();
    if (id.equals(ROOT)) {
      if (cat.all.isEmpty()) { r.add(folder(HINT, "افتح Sanad Player على الجوال أول")); return r; }
      r.add(folder(FAV, "المفضلة"));
      r.add(folder(REC, "آخر المشاهدة"));
      r.add(folder(CATS, "الأقسام"));
    } else if (id.equals(CATS) && cat.groups.size() > 12 && cat.sections.size() > 1) {
      for (int i = 0; i < cat.sections.size(); i++) r.add(folder(SEC + i, cat.sections.get(i)));
    } else if (id.equals(CATS) || id.startsWith(SEC)) {
      int s = id.startsWith(SEC) ? num(id, SEC.length()) : -1;
      String only = s >= 0 && s < cat.sections.size() ? cat.sections.get(s) : null;
      for (int i = 0; i < cat.groups.size(); i++) {
        CarCatalog.Group g = cat.groups.get(i);
        if (only == null || only.equals(g.section)) r.add(folder(GRP + i, g.name));
      }
    } else {
      for (CarCatalog.Channel c : channels(id)) r.add(entry(id, c));
    }
    return r;
  }

  private static ImmutableList<MediaItem> page(List<MediaItem> l, int page, int size) {
    long from = Math.min(l.size(), (long) page * size), to = Math.min(l.size(), from + size);
    return ImmutableList.copyOf(l.subList((int) from, (int) to));
  }

  private List<MediaItem> found(String q) {
    List<MediaItem> r = new ArrayList<>();
    for (CarCatalog.Channel c : cat.search(q)) r.add(entry(FIND, c));
    return r;
  }

  private final class Library implements MediaLibrarySession.Callback {
    @NonNull @Override public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @Nullable LibraryParams p) {
      return Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Sanad Player"), p));
    }

    @NonNull @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String id, int page, int size, @Nullable LibraryParams p) {
      return Futures.immediateFuture(LibraryResult.ofItemList(page(children(id), page, size), p));
    }

    @NonNull @Override public ListenableFuture<LibraryResult<MediaItem>> onGetItem(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String id) {
      int cut = id.lastIndexOf('|');
      CarCatalog.Channel c = cut > 0 ? cat.byId.get(id.substring(cut + 1)) : null;
      if (c == null) return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
      return Futures.immediateFuture(LibraryResult.ofItem(entry(id.substring(0, cut), c), null));
    }

    @NonNull @Override public ListenableFuture<LibraryResult<Void>> onSearch(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String q, @Nullable LibraryParams p) {
      s.notifySearchResultChanged(b, q, found(q).size(), p);
      return Futures.immediateFuture(LibraryResult.ofVoid());
    }

    @NonNull @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String q, int page, int size, @Nullable LibraryParams p) {
      return Futures.immediateFuture(LibraryResult.ofItemList(page(found(q), page, size), p));
    }

    /** One tap (or a voice request) becomes the whole list it came from, starting at that channel. */
    @NonNull @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo b, @NonNull List<MediaItem> items, int start, long pos) {
      List<MediaItem> out = new ArrayList<>();
      int at = 0;
      if (!items.isEmpty()) {
        MediaItem want = items.get(start >= 0 && start < items.size() ? start : 0);
        String id = want.mediaId, q = want.requestMetadata.searchQuery;
        int cut = id.lastIndexOf('|');
        CarCatalog.Channel c = cut > 0 ? cat.byId.get(id.substring(cut + 1)) : null;
        if (c != null) {
          String list = id.substring(0, cut);
          List<CarCatalog.Channel> l = channels(list);
          at = l.indexOf(c);
          if (at < 0) { at = 0; out.add(playable(FIND, c)); }
          else for (CarCatalog.Channel x : l) out.add(playable(list, x));
        } else {
          List<CarCatalog.Channel> l = q != null && !q.trim().isEmpty() ? cat.search(q) : !cat.recents.isEmpty() ? cat.recents : cat.favs;
          for (CarCatalog.Channel x : l) out.add(playable(FIND, x));
        }
      }
      return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(out, at, C.TIME_UNSET));
    }

    @NonNull @Override public ListenableFuture<List<MediaItem>> onAddMediaItems(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo b, @NonNull List<MediaItem> items) {
      List<MediaItem> out = new ArrayList<>();
      for (MediaItem m : items) {
        int cut = m.mediaId.lastIndexOf('|');
        CarCatalog.Channel c = cut > 0 ? cat.byId.get(m.mediaId.substring(cut + 1)) : null;
        if (c != null) out.add(playable(m.mediaId.substring(0, cut), c));
      }
      return Futures.immediateFuture(out);
    }
  }
}
