package com.faire.core.jobqueue

/**
 * Wrapper around a map of job handler providers.
 *
 * Must be injected with [ForSqsConsumers].
 *
 * @see [AllJobHandlersModule]
 */
class AllJobHandlers internal constructor(
    private val handlers: Map<String, JobHandlerProvider<MqJob>>,
) : Map<String, JobHandlerProvider<MqJob>> by handlers {
    override fun get(key: String): JobHandlerProvider<MqJob> = handlers.getValue(key)
}
