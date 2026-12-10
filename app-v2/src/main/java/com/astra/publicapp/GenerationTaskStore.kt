package com.astra.publicapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small durable task journal. commit() is intentional: a task transition must be
 * on disk before the caller proceeds to the next irreversible provider action.
 */
class GenerationTaskStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "astra_generation_tasks_v1", Context.MODE_PRIVATE
    )

    @Synchronized
    fun save(task: GenerationTask): Boolean {
        val all = readAll().associateBy { it.id }.toMutableMap()
        all[task.id] = task
        return writeAll(all.values.sortedByDescending { it.updatedAt })
    }

    @Synchronized
    fun get(taskId: String): GenerationTask? =
        readAll().firstOrNull { it.id == taskId }

    @Synchronized
    fun latest(): GenerationTask? =
        readAll().maxByOrNull { it.updatedAt }

    @Synchronized
    fun active(): List<GenerationTask> = readAll().filter {
        it.status !in setOf(
            GenerationTask.Status.COMPLETED,
            GenerationTask.Status.FAILED,
            GenerationTask.Status.CANCELLED
        )
    }

    @Synchronized
    fun update(taskId: String, transform: (GenerationTask) -> GenerationTask): GenerationTask? {
        val all = readAll().associateBy { it.id }.toMutableMap()
        val current = all[taskId] ?: return null
        val updated = transform(current).copy(updatedAt = System.currentTimeMillis())
        all[taskId] = updated
        return if (writeAll(all.values.sortedByDescending { it.updatedAt })) updated else null
    }

    @Synchronized
    fun setStatus(taskId: String, status: GenerationTask.Status): Boolean =
        update(taskId) { it.copy(status = status) } != null

    @Synchronized
    fun setProviderTaskId(taskId: String, providerTaskId: String): Boolean =
        update(taskId) {
            it.copy(providerTaskId = providerTaskId, status = GenerationTask.Status.GENERATING)
        } != null

    private fun readAll(): List<GenerationTask> {
        val raw = prefs.getString(KEY, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(GenerationTask.fromJson(item))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeAll(tasks: Collection<GenerationTask>): Boolean {
        val array = JSONArray()
        tasks.forEach { array.put(it.toJson()) }
        return prefs.edit().putString(KEY, array.toString()).commit()
    }

    companion object {
        private const val KEY = "tasks"
    }
}
