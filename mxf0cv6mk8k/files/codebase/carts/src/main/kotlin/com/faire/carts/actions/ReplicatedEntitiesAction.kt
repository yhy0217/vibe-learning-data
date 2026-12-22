package com.faire.carts.actions

import com.faire.api.ApiException
import com.faire.core.env.Env
import com.faire.core.event.GetReplicatedEntitiesServiceRequest
import com.faire.core.event.GetReplicatedEntitiesServiceResponse
import com.faire.core.event.ReplicatedEntitiesGetReplicatedEntitiesBlockingServer
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.misk.event.ReplicatedEntitiesService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * Action that can be used to check if an entity was replicated to a service.
 * Mostly for smoke-tests in which we want to check if an entity was replicated to a service before proceeding with
 * the test case, avoiding flaky tests.
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class ReplicatedEntitiesAction @Inject internal constructor(
    private val env: Env,
    private val replicatedEntitiesService: ReplicatedEntitiesService,
) : WebAction, ReplicatedEntitiesGetReplicatedEntitiesBlockingServer {

    @AnyServiceAccess
    @LogRequest
    override fun GetReplicatedEntities(
        request: GetReplicatedEntitiesServiceRequest,
    ): GetReplicatedEntitiesServiceResponse {
        if (env.isProduction) {
            throw ApiException.notFound()
        }

        return replicatedEntitiesService.getReplicatedEntities(request)
    }
}
