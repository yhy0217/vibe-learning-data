package com.faire.core.event

/** Reports success or failure from event services */
sealed class EventServiceResult(
    val isSuccess: Boolean,
) {
    /** Success by event service */
    class Success : EventServiceResult(true)

    /** Failure by event service */
    class Failure(val message: String) : EventServiceResult(false)
}
