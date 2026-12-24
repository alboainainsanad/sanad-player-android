package com.sanad.player;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** The channel list the app hands to the car: favourites, recent channels and categories. Hidden and locked ones never reach it. */
final class CarCatalog {
  static final class Channel { String id, name, group, url, logo; }
  static final class Group { String name, section; final List<Channel> items = new ArrayList<>(); }

  final List<Channel> all = new ArrayList<>(), favs = new ArrayList<>(), recents = new ArrayList<>();
  final List<Group> groups = new ArrayList<>();
  final List<String> sections = new ArrayList<>();
  final Map<String, Channel> byId = new HashMap<>();

  private static File file(Context c) { return new File(c.getFilesDir(), "car.json"); }

  static void save(Context c, String json) throws IOException {
    File tmp = new File(c.getFilesDir(), "car.json.tmp");
    try (FileOutputStream os = new FileOutputStream(tmp)) { os.write(json.getBytes(StandardCharsets.UTF_8)); }
    if (!tmp.renameTo(file(c))) throw new IOException("rename failed");
  }

  static CarCatalog load(Context c) {
    try (InputStream in = new FileInputStream(file(c))) {
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      byte[] buf = new byte[65536];
      for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
      return parse(b.toString("UTF-8"));
    } catch (Exception e) {
      return new CarCatalog();      // nothing saved yet
    }
  }

  static CarCatalog parse(String json) throws Exception {
    CarCatalog k = new CarCatalog();
    JSONObject o = new JSONObject(json);
    JSONArray ch = o.getJSONArray("ch");
    for (int i = 0; i < ch.length(); i++) {
      JSONObject x = ch.getJSONObject(i);
      Channel c = new Channel();
      c.id = UUID.nameUUIDFromBytes(x.getString("k").getBytes(StandardCharsets.UTF_8)).toString();
      c.name = x.optString("n");
      c.group = x.optString("g");
      c.url = x.optString("u");
      c.logo = x.optString("l");
      k.all.add(c);
      k.byId.put(c.id, c);
    }
    k.pick(o.getJSONArray("fav"), k.favs);
    k.pick(o.getJSONArray("rec"), k.recents);
    JSONArray gs = o.getJSONArray("groups");
    for (int i = 0; i < gs.length(); i++) {
      JSONObject x = gs.getJSONObject(i);
      Group g = new Group();
      g.name = x.optString("n");
      g.section = x.optString("s");
      k.pick(x.getJSONArray("c"), g.items);
      k.groups.add(g);
      if (!k.sections.contains(g.section)) k.sections.add(g.section);
    }
    return k;
  }

  private void pick(JSONArray ix, List<Channel> to) {
    for (int i = 0; i < ix.length(); i++) {
      int n = ix.optInt(i, -1);
      if (n >= 0 && n < all.size()) to.add(all.get(n));
    }
  }

  List<Channel> search(String q) {
    String s = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    List<Channel> r = new ArrayList<>();
    if (s.isEmpty()) return r;
    for (Channel c : all) if (c.name.toLowerCase(Locale.ROOT).contains(s)) { r.add(c); if (r.size() >= 50) return r; }
    if (r.isEmpty()) for (Channel c : all) if (c.group.toLowerCase(Locale.ROOT).contains(s)) { r.add(c); if (r.size() >= 50) break; }
    return r;
  }
}
