// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.api

import com.faire.capabilities.AiToolsServiceAccountChecker
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.pdp.ProductPageResponseFetcher
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BatchProductRequest
import com.faire.proto.data.BatchProductResponse
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import com.faire.webserver.WireFilterBehaviour
import com.faire.webserver.WireFilterBehaviour.BehaviourType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Consumes
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

private val logger = Logger.getLogger(ProductArea.AI_TOOLS)

@Singleton
@Path("/api/internal/products")
@TagProductArea(ProductArea.AI_TOOLS)
internal class InternalProductApi @Inject constructor(
    private val productPageResponseFetcher: ProductPageResponseFetcher,
    private val aiToolsServiceAccountChecker: AiToolsServiceAccountChecker,
) {
    /** Used by FLARE apps via delegation to batch-fetch product data as the user would see it. */
    @TagProductArea(ProductArea.AI_TOOLS)
    @POST
    @Path("/batch-fetch")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.EXTRA_LOW)
    @WireFilterBehaviour(BehaviourType.PARALLELIZED)
    @UserSession(allowedRoles = [UserRole.ALL])
    @LogRequest
    fun getProductsBatch(request: BatchProductRequest): BatchProductResponse {
        aiToolsServiceAccountChecker.requireAiTools()
        val productTokens = request.productTokens.map { it.toToken<PRODUCT>() }

        val response = productPageResponseFetcher.fetch(productTokens)

        logger.info {
            val productResponseCount = response.productResponses.size
            val ineligibleProductTokenCount = response.ineligibleProductTokens.size
            "Returning $productResponseCount product responses and $ineligibleProductTokenCount ineligible product tokens"
        }
        return response
    }
}
