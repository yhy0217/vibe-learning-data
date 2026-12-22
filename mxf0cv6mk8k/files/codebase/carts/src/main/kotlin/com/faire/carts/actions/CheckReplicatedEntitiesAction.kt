package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.CartsReplicatedEntitiesService
import com.faire.carts.proto.CartsServiceCheckReplicatedEntitiesBlockingServer
import com.faire.carts.proto.CheckReplicatedEntitiesRequest
import com.faire.carts.proto.CheckReplicatedEntitiesResponse
import com.faire.carts.proto.ReplicatedEntityResponse
import com.faire.core.env.Env
import com.faire.core.event.GetReplicatedEntitiesServiceRequest
import com.faire.core.event.GetReplicatedEntitiesServiceResponse
import com.faire.core.event.ReplicatedEntityServiceResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
@OpenForTesting
@Deprecated("This action is deprecated in favor of the core implementation to serve all services")
internal class CheckReplicatedEntitiesAction @Inject constructor(
    private val env: Env,
    private val cartsReplicatedEntitiesService: CartsReplicatedEntitiesService,
) : WebAction, CartsServiceCheckReplicatedEntitiesBlockingServer {
    @AnyServiceAccess
    @LogRequest
    override fun CheckReplicatedEntities(request: CheckReplicatedEntitiesRequest): CheckReplicatedEntitiesResponse {
        if (env.isProduction) {
            throw badRequest("Replication check should only be used in staging")
        }

        return cartsReplicatedEntitiesService.getReplicatedEntities(
            GetReplicatedEntitiesServiceRequest(entityTokens = request.entityTokens),
        ).toReplicatedEntitiesResponse()
    }

    private fun GetReplicatedEntitiesServiceResponse.toReplicatedEntitiesResponse(): CheckReplicatedEntitiesResponse {
        return CheckReplicatedEntitiesResponse(entitiesResponse = entitiesResponse.map { it.toReplicatedEntityResponse() })
    }

    private fun ReplicatedEntityServiceResponse.toReplicatedEntityResponse(): ReplicatedEntityResponse {
        return ReplicatedEntityResponse(
            entityToken = entityToken,
            sourceVersion = sourceVersion,
        )
    }
}
