package com.astra.publicapp

import org.json.JSONObject
import java.util.UUID

/**
 * Provider-neutral task record. Provider-specific identifiers and settings remain
 * attached to the task so a restored task can resume observation without resubmitting.
 */
data class GenerationTask(
    val id: String = UUID.randomUUID().toString(),
    val provider: String,
    val prompt: String,
    val status: Status = Status.QUEUED,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val providerTaskId: String? = null,
    val settingsJson: String = "{}",
    val resultUri: String? = null,
    val error: String? = null
) {
    enum class Status {
        QUEUED, PREPARING, SUBMITTING, SUBMITTED, GENERATING,
        VERIFYING, DOWNLOADING, COMPLETED, RETRY_WAIT, FAILED, CANCELLED
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("provider", provider)
        .put("prompt", prompt)
        .put("status", status.name)
        .put("createdAt", createdAt)
        .put("updatedAt", updatedAt)
        .put("providerTaskId", providerTaskId ?: JSONObject.NULL)
        .put("settingsJson", settingsJson)
        .put("resultUri", resultUri ?: JSONObject.NULL)
        .put("error", error ?: JSONObject.NULL)

    companion object {
        fun fromJson(json: JSONObject): GenerationTask {
            val statusName = json.optString("status", Status.QUEUED.name)
            val status = runCatching { Status.valueOf(statusName) }.getOrDefault(Status.QUEUED)
            return GenerationTask(
                id = json.optString("id"),
                provider = json.optString("provider"),
                prompt = json.optString("prompt"),
                status = status,
                createdAt = json.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = json.optLong("updatedAt", System.currentTimeMillis()),
                providerTaskId = json.optString("providerTaskId").takeIf { it.isNotBlank() && it != "null" },
                settingsJson = json.optString("settingsJson", "{}"),
                resultUri = json.optString("resultUri").takeIf { it.isNotBlank() && it != "null" },
                error = json.optString("error").takeIf { it.isNotBlank() && it != "null" }
            )
        }
    }
}
