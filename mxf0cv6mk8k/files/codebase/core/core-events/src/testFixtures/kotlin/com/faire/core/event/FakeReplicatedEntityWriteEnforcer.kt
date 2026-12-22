package com.faire.core.event

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeReplicatedEntityWriteEnforcer @Inject constructor() : ReplicatedEntityWriteEnforcer {
    @Deprecated(
        message = "Do not use unless this block is permanent and provides replication writes.",
        level = DeprecationLevel.WARNING,
    )
    override fun <R> allowReplicatedEntityWrites(block: () -> R): R = block()

    override fun <R> exceptionallyAllowReplicatedEntityWrites(ticket: String, block: () -> R): R = block()
}
