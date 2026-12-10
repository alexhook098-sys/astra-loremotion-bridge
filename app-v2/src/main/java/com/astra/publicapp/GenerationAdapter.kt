package com.astra.publicapp

/**
 * Provider plug-in contract. Each website implements only its own interaction
 * and task/result identification. Task persistence and chat presentation remain
 * provider-neutral.
 *
 * Implementations must never infer a task from an old media URL or scrape a
 * generic page-wide video list. submit() must return the provider's own task ID.
 */
interface GenerationAdapter {
    val providerId: String
    val displayName: String

    interface Events {
        fun onState(taskId: String, status: GenerationTask.Status, detail: String? = null)
        fun onProviderTaskId(taskId: String, providerTaskId: String)
        fun onResult(taskId: String, mediaUri: String)
        fun onFailure(taskId: String, reason: String, retryable: Boolean)
    }

    /** Verify that the provider page/session is ready without changing user settings. */
    fun prepare(task: GenerationTask, events: Events)

    /** Submit exactly once and report the provider's new task ID before observing it. */
    fun submit(task: GenerationTask, events: Events)

    /** Resume observing an already-submitted provider task; must not submit again. */
    fun observe(task: GenerationTask, events: Events)

    fun cancel(task: GenerationTask)
}
