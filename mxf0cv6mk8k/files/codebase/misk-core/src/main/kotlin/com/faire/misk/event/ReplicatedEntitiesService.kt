package com.faire.misk.event

import com.faire.core.event.GetReplicatedEntitiesServiceRequest
import com.faire.core.event.GetReplicatedEntitiesServiceResponse

/**
 * Interface that can be used to check if an entity is replicated in a service.
 */
interface ReplicatedEntitiesService {
    /**
     * Return the list of entities found in the service. This method must not block the caller until the replication
     * is complete, it should return the list of entities that are already replicated if any otherwise an empty list.
     */
    fun getReplicatedEntities(request: GetReplicatedEntitiesServiceRequest): GetReplicatedEntitiesServiceResponse
}
