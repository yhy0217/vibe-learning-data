package com.faire.core.event

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

enum class EventConfigKey(
    internal val defaultValue: String?,
) : ConfigKey by ConfigKeyData(defaultValue) {
    IN_MEMORY_EVENT_RETRY_THREAD_POOL_SIZE("1"),
    IN_MEMORY_EVENT_RETRY_MAX_ATTEMPTS("3"),
    IN_MEMORY_EVENT_RETRY_INITIAL_DELAY_SECONDS("1"),
    IN_MEMORY_EVENT_RETRY_MAX_DELAY_SECONDS("30"),
    IN_MEMORY_EVENT_RETRY_BACKOFF_MULTIPLIER("2.0"),
    IN_MEMORY_EVENT_RETRY_JITTER_FACTOR("0.1"),
    IN_MEMORY_EVENT_RETRY_MAX_PENDING_TASKS("100"),
}
