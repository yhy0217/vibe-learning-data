package com.faire.core.event

/**
 * Factory for [ReplicatedEntitiesClient].
 */
interface ReplicatedEntitiesClientFactory {
    fun createByName(serviceName: String): ReplicatedEntitiesClient
}
