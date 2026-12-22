package com.faire.core.event

interface ReplicatedEntityWriteEnforcer {
    @Deprecated(
        message = "Do not use unless this block is permanent and provides replication writes.",
        level = DeprecationLevel.WARNING,
    )
    fun <R> allowReplicatedEntityWrites(block: () -> R): R

    /**
     * **Exceptionally** allows writes to replicated entities. This is only used in temporary cases where a write is
     * required to unblock functionality. The JIRA ticket is required to track the reason for the exception.
     */
    fun <R> exceptionallyAllowReplicatedEntityWrites(ticket: String, block: () -> R): R
}
