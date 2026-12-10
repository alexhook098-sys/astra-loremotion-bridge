package com.astra.publicapp;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Synchronous durable journal: persist task identity before any provider-side submit. */
public final class SiteTaskStore {
    private final SharedPreferences prefs;

    public SiteTaskStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("astra_site_tasks_v1", Context.MODE_PRIVATE);
    }

    public synchronized boolean save(SiteTask task) {
        if (task == null) return false;
        List<SiteTask> all = readAll();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(task.id)) { all.set(i, task); return write(all); }
        }
        all.add(task);
        return write(all);
    }

    public synchronized SiteTask get(String id) {
        for (SiteTask task : readAll()) if (task.id.equals(id)) return task;
        return null;
    }

    public synchronized List<SiteTask> recoverable() {
        List<SiteTask> result = new ArrayList<>();
        for (SiteTask task : readAll()) {
            if (task.state != SiteTask.State.COMPLETED && task.state != SiteTask.State.FAILED
                    && task.state != SiteTask.State.CANCELLED) result.add(task);
        }
        return Collections.unmodifiableList(result);
    }

    public synchronized boolean update(String id, SiteTask next) {
        if (id == null || next == null || !id.equals(next.id)) return false;
        List<SiteTask> all = readAll();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(id)) { all.set(i, next); return write(all); }
        }
        return false;
    }

    private List<SiteTask> readAll() {
        List<SiteTask> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString("tasks", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) result.add(SiteTask.fromJson(item));
            }
        } catch (Exception ignored) { }
        return result;
    }

    private boolean write(List<SiteTask> tasks) {
        try {
            JSONArray array = new JSONArray();
            for (SiteTask task : tasks) array.put(task.toJson());
            return prefs.edit().putString("tasks", array.toString()).commit();
        } catch (Exception e) {
            return false;
        }
    }
}
