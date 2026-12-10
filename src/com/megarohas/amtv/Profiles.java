package com.megarohas.amtv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Several Apple IDs on one TV: each profile has its own WebView data directory (cookies, local
 * storage, cache), so its own Apple Music sign-in, cached shelves and storefront.
 *
 * Profile 0 uses the WebView's default directory, so an install from before profiles keeps its
 * sign-in. Others use WebView.setDataDirectorySuffix("p" + id), which a process can set only once,
 * before any WebView: switching profiles restarts the app's process (see Restart).
 */
final class Profiles {
    static final class Profile {
        final int id;
        final String name;
        final String photo;                           // the Apple Music profile picture's URL, or ""
        final boolean named;                          // a name typed by someone: the account's never replaces it

        Profile(int id, String name, String photo, boolean named) {
            this.id = id;
            this.name = name;
            this.photo = photo == null ? "" : photo;
            this.named = named;
        }
    }

    private static final String KEY_LIST = "profiles", KEY_CURRENT = "profile", KEY_NEXT_ID = "profileNextId", KEY_WIPE = "profilesToWipe";
    static final int MAX = 8, MAX_NAME = 30;

    private final SharedPreferences sp;
    private final String defaultName;                 // "Profile %1$d", in the interface's language

    Profiles(Context c, String defaultName) {
        sp = c.getSharedPreferences("amtv", Context.MODE_PRIVATE);
        this.defaultName = defaultName;
    }

    /** All profiles, in creation order; never empty (a fresh install has profile 0 only). */
    List<Profile> list() {
        ArrayList<Profile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString(KEY_LIST, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                int id = o.getInt("id");
                if (id >= 0 && find(out, id) == null) {
                    String n = clean(o.optString("name"), id);
                    // Saved before "named" existed: a name other than "Profile N" was typed by someone.
                    boolean named = o.has("named") ? o.optBoolean("named") : !n.equals(String.format(defaultName, id + 1));
                    out.add(new Profile(id, n, photoUrl(o.optString("photo")), named));
                }
            }
        } catch (JSONException e) { /* unreadable: start over with the default profile */ }
        if (out.isEmpty()) out.add(new Profile(0, String.format(defaultName, 1), "", false));
        return out;
    }

    int current() {
        List<Profile> l = list();
        int id = sp.getInt(KEY_CURRENT, l.get(0).id);
        return find(l, id) != null ? id : l.get(0).id;
    }

    Profile get(int id) {
        return find(list(), id);
    }

    /** Written at once (commit): a profile switch kills the process right after. */
    void setCurrent(int id) {
        sp.edit().putInt(KEY_CURRENT, id).commit();
    }

    /** A new profile's id, or -1 when there are already MAX. */
    int add(String name) {
        List<Profile> l = list();
        if (l.size() >= MAX) return -1;
        // Ids are never reused: a deleted profile's data may still be waiting to be wiped (removeInUse).
        int id = sp.getInt(KEY_NEXT_ID, 1);
        for (Profile p : l) id = Math.max(id, p.id + 1);
        sp.edit().putInt(KEY_NEXT_ID, id + 1).commit();
        l.add(new Profile(id, typed(name) ? clean(name, id) : freeName(l), "", typed(name)));
        save(l);
        return id;
    }

    void rename(int id, String name) {
        List<Profile> l = list();
        for (int i = 0; i < l.size(); i++) if (l.get(i).id == id) l.set(i, new Profile(id, clean(name, id), l.get(i).photo, typed(name)));
        save(l);
    }

    /**
     * The signed-in account's own name (its Apple Music profile), for a profile nobody named:
     * "Profile 2" becomes "Armando" at the first sign-in. False when nothing changed.
     */
    boolean setAccountName(int id, String name) {
        if (!typed(name)) return false;
        List<Profile> l = list();
        for (int i = 0; i < l.size(); i++) {
            Profile p = l.get(i);
            String n = clean(name, id);
            if (p.id != id || p.named || p.name.equals(n)) continue;
            l.set(i, new Profile(id, n, p.photo, false));
            save(l);
            return true;
        }
        return false;
    }

    private static boolean typed(String name) {
        return name != null && !name.trim().isEmpty();
    }

    /** Remember (or, with "", forget) a profile's picture URL; false when it didn't change. */
    boolean setPhoto(int id, String url) {
        String u = photoUrl(url);
        List<Profile> l = list();
        for (int i = 0; i < l.size(); i++) {
            Profile p = l.get(i);
            if (p.id != id) continue;
            if (p.photo.equals(u)) return false;
            l.set(i, new Profile(id, p.name, u, p.named));
            save(l);
            return true;
        }
        return false;
    }

    /** Only Apple's image servers: anything else is dropped. */
    static String photoUrl(String url) {
        return url != null && url.length() < 1000 && url.matches("https://[a-z0-9.-]+\\.mzstatic\\.com/[^\\s\"'<>]*") ? url : "";
    }

    /** The downloaded picture, shown by "Who's listening?" before any page loads. */
    static File photoFile(Context c, int id) {
        return new File(new File(c.getFilesDir(), "avatars"), id + ".jpg");
    }

    /** Forget a profile and delete its sign-in and data. Never the one this process is using. */
    boolean remove(Context c, int id, int inUse) {
        List<Profile> l = list();
        Profile p = find(l, id);
        if (p == null || id == inUse || l.size() < 2) return false;
        l.remove(p);
        save(l);
        wipe(c, id);
        return true;
    }

    /**
     * Forget the profile in use. Its WebView data can't be deleted by the process using it: it is
     * wiped by the next start (wipePending), before any WebView. The next profile becomes current;
     * with none left, a fresh one (signed out) takes its place. Returns how many profiles are left.
     */
    int removeInUse(int id) {
        List<Profile> l = list();
        Profile p = find(l, id);
        if (p == null) return l.size();
        l.remove(p);
        try {
            JSONArray w = new JSONArray(sp.getString(KEY_WIPE, "[]"));
            w.put(id);
            sp.edit().putString(KEY_WIPE, w.toString()).commit();
        } catch (JSONException e) { /* then its data stays: harmless */ }
        if (l.isEmpty()) {
            int fresh = sp.getInt(KEY_NEXT_ID, 1);
            fresh = Math.max(fresh, id + 1);
            sp.edit().putInt(KEY_NEXT_ID, fresh + 1).commit();
            l.add(new Profile(fresh, String.format(defaultName, 1), "", false));
        }
        save(l);
        setCurrent(l.get(0).id);
        return l.size();
    }

    /** At start, before any WebView: wipe the data of profiles deleted while in use. */
    void wipePending(Context c) {
        String w = sp.getString(KEY_WIPE, "[]");
        if ("[]".equals(w)) return;
        try {
            JSONArray a = new JSONArray(w);
            for (int i = 0; i < a.length(); i++) if (get(a.getInt(i)) == null) wipe(c, a.getInt(i));
        } catch (JSONException e) { /* unreadable: nothing to wipe */ }
        sp.edit().remove(KEY_WIPE).commit();
    }

    private void wipe(Context c, int id) {
        sp.edit().remove(storefrontKey(id)).commit();
        photoFile(c, id).delete();
        String sfx = suffix(id);
        // WebView keeps its data in <data>/app_webview[_suffix] and its cache in <cache>/WebView[_suffix].
        deleteTree(new File(c.getDataDir(), sfx == null ? "app_webview" : "app_webview_" + sfx));
        deleteTree(new File(c.getCacheDir(), sfx == null ? "WebView" : "WebView_" + sfx));
    }

    /** The WebView data directory suffix of a profile; null for profile 0 (the default directory). */
    static String suffix(int id) {
        return id == 0 ? null : "p" + id;
    }

    /** Where the account's storefront is remembered; profile 0 keeps the key from before profiles. */
    static String storefrontKey(int id) {
        return id == 0 ? "storefront" : "storefront.p" + id;
    }

    /** {"current":id,"list":[{"id":…,"name":…}]} for the interface's Settings. */
    String json(int inUse) {
        JSONObject o = new JSONObject();
        try {
            o.put("current", inUse);
            o.put("list", toJson(list()));
        } catch (JSONException e) { /* not with these values */ }
        return o.toString();
    }

    private void save(List<Profile> l) {
        sp.edit().putString(KEY_LIST, toJson(l).toString()).commit();
    }

    private static JSONArray toJson(List<Profile> l) {
        JSONArray a = new JSONArray();
        try {
            for (Profile p : l) a.put(new JSONObject().put("id", p.id).put("name", p.name).put("photo", p.photo).put("named", p.named));
        } catch (JSONException e) { /* not with these values */ }
        return a;
    }

    /** "Profile N" for the profile about to be Nth, or the next N no other profile is called: ids keep growing, the names don't. */
    private String freeName(List<Profile> l) {
        for (int n = l.size() + 1; ; n++) {
            String name = String.format(defaultName, n);
            boolean used = false;
            for (Profile p : l) if (p.name.equals(name)) used = true;
            if (!used) return name;
        }
    }

    private String clean(String name, int id) {
        String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}]", " ").trim();
        if (n.length() > MAX_NAME) n = n.substring(0, MAX_NAME).trim();
        return n.isEmpty() ? String.format(defaultName, id + 1) : n;
    }

    private static Profile find(List<Profile> l, int id) {
        for (Profile p : l) if (p.id == id) return p;
        return null;
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
