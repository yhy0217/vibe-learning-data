package com.faire.core.event.replication

import com.faire.core.event.replication.ReplicatedEntityWriteStateContainer.EnforcementState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val enforceWritesFromEventConsumers = ThreadLocal.withInitial<EnforcementState> { EnforcementState.BLOCKED }

@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class ReplicatedEntityWriteStateContainer @Inject constructor() {
    fun getWriteEnforcementState(): EnforcementState = enforceWritesFromEventConsumers.get()

    internal inline fun <R> allowReplicatedEntityWrites(block: () -> R): R {
        return executeInBlock(EnforcementState.ALLOWED, block)
    }

    /**
     * **Exceptionally** allows writes to replicated entities. This is only used in temporary cases where a write is
     * required to unblock functionality. The JIRA ticket is required to track the reason for the exception.
     */
    internal inline fun <R> exceptionallyAllowReplicatedEntityWrites(block: () -> R): R {
        return executeInBlock(EnforcementState.EXCEPTIONALLY_ALLOWED, block)
    }

    private inline fun <R> executeInBlock(state: EnforcementState, block: () -> R): R {
        val previousValue = enforceWritesFromEventConsumers.get()
        enforceWritesFromEventConsumers.set(state)
        try {
            return block()
        } finally {
            enforceWritesFromEventConsumers.set(previousValue)
        }
    }

    enum class EnforcementState(
        val allowed: Boolean,
        val throwException: Boolean,
    ) {
        /**
         * Allowed to write to replicated entities, no exception is thrown or logged.
         */
        ALLOWED(allowed = true, throwException = false),

        /**
         * Allowed to write to replicated entities, exception is logged when write is attempted.
         */
        EXCEPTIONALLY_ALLOWED(allowed = false, throwException = false),

        /**
         * Not allowed to write to replicated entities, exception is thrown if write is attempted.
         */
        BLOCKED(allowed = false, throwException = true),
    }
}
