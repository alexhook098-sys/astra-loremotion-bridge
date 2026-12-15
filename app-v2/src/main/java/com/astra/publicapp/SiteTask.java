package com.astra.publicapp;

import org.json.JSONObject;
import java.util.UUID;

/** Durable, provider-neutral generation job identity and lifecycle. */
public final class SiteTask {
    public enum State {
        QUEUED, PREPARING, SUBMITTING, SUBMITTED, GENERATING,
        VERIFYING, DOWNLOADING, COMPLETED, RETRY_WAIT, NEEDS_RECONCILIATION, FAILED, CANCELLED
    }

    public final String id;
    public final String siteId;
    public final String prompt;
    public final String providerTaskId;
    public final State state;
    public final long createdAt;
    public final long updatedAt;
    public final String resultUri;
    public final String error;

    public SiteTask(String id, String siteId, String prompt, String providerTaskId,
                    State state, long createdAt, long updatedAt, String resultUri, String error) {
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.siteId = siteId;
        this.prompt = prompt;
        this.providerTaskId = providerTaskId;
        this.state = state == null ? State.QUEUED : state;
        this.createdAt = createdAt <= 0 ? System.currentTimeMillis() : createdAt;
        this.updatedAt = updatedAt <= 0 ? this.createdAt : updatedAt;
        this.resultUri = resultUri;
        this.error = error;
    }

    public static SiteTask create(String siteId, String prompt) {
        long now = System.currentTimeMillis();
        return new SiteTask(null, siteId, prompt, null, State.QUEUED, now, now, null, null);
    }

    public SiteTask withState(State next, String message) {
        return new SiteTask(id, siteId, prompt, providerTaskId, next, createdAt,
                System.currentTimeMillis(), resultUri, message);
    }

    public SiteTask withProviderTaskId(String providerId) {
        return new SiteTask(id, siteId, prompt, providerId, State.SUBMITTED, createdAt,
                System.currentTimeMillis(), resultUri, null);
    }

    public SiteTask withResult(String uri) {
        return new SiteTask(id, siteId, prompt, providerTaskId, State.COMPLETED, createdAt,
                System.currentTimeMillis(), uri, null);
    }

    JSONObject toJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id).put("siteId", siteId).put("prompt", prompt)
                .put("providerTaskId", providerTaskId == null ? JSONObject.NULL : providerTaskId)
                .put("state", state.name()).put("createdAt", createdAt).put("updatedAt", updatedAt)
                .put("resultUri", resultUri == null ? JSONObject.NULL : resultUri)
                .put("error", error == null ? JSONObject.NULL : error);
    }

    static SiteTask fromJson(JSONObject j) {
        State state;
        try { state = State.valueOf(j.optString("state", "QUEUED")); }
        catch (Exception e) { state = State.QUEUED; }
        return new SiteTask(j.optString("id"), j.optString("siteId"), j.optString("prompt"),
                nullable(j, "providerTaskId"), state, j.optLong("createdAt"), j.optLong("updatedAt"),
                nullable(j, "resultUri"), nullable(j, "error"));
    }

    private static String nullable(JSONObject j, String key) {
        String value = j.optString(key, "");
        return value.isEmpty() || "null".equals(value) ? null : value;
    }
}
