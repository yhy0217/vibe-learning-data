// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

package com.faire.product.api

import com.faire.api.DarkReads
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.CriticalUserJourney
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.pdp.ProductDetailPageReader
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.RecordedMetadata
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.UserRole
import com.faire.ratelimit.BackendTeapotEndpointRateLimitingService
import com.faire.settings.AntiAbuseSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.webserver.ExtraMediaTypes
import com.faire.webserver.JerseyResourceModule
import com.faire.webserver.MonitorLatency
import com.faire.webserver.WireFilterBehaviour
import com.faire.webserver.WireFilterBehaviour.BehaviourType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

object ProductApiV2Module : JerseyResourceModule() {
    override fun configure() {
        bindResource<ProductApiV2>()
    }
}

/**
 * Defines V2 of product API for interacting with products.
 */
@Singleton
@Path("/api/v2/product")
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductApiV2 @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val backendTeapotEndpointRateLimitingService: BackendTeapotEndpointRateLimitingService,
    private val settings: Settings,
    private val productDetailPageReader: ProductDetailPageReader,
) {

    /** Fetch product details for retailers relevant to the product page */
    @GET
    @Path("/{product_token}")
    @DarkReads
    @TagCriticalUserJourney([CriticalUserJourney.EVALUATE])
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @TagProductArea(ProductArea.PRODUCT_PAGE)
    @EndpointPriority(priority = Priority.CRITICAL)
    @RequiredCapabilities([CapabilityEnum.VIEW_PRODUCT])
    @WireFilterBehaviour(BehaviourType.PARALLELIZED)
    @RecordProductsInfraHealthMetadata(
        request = MetadataComputer.Ignore::class,
        response = ProductPageResponseMetadataComputer::class,
    )
    fun getProduct(
        // The token of the product to retrieve. Required
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): ProductPageResponse {
        val sessionData = sessionDataProvider.get()
        if (sessionData != null) {
            backendTeapotEndpointRateLimitingService.maybeRateLimitAuthenticatedEndpoint(
                rateLimitConfigurations = settings.get(
                    SettingIdentifierType.RetailerTokenOrBrandTokenOrLoggedOutSessionToken.getFromSession(sessionData),
                    AntiAbuseSetting.PRODUCT_V2_TEAPOT_RATE_LIMITING_CONFIG,
                ),
            )
        }
        backendTeapotEndpointRateLimitingService.maybeRateLimitUnauthenticatedEndpointByAsn(
            rateLimitConfigurations = settings.get(AntiAbuseSetting.PRODUCT_V2_ASN_TEAPOT_RATE_LIMITING_CONFIG),
        )

        return productDetailPageReader.getProductDetailPage(productToken)
    }

    object ProductPageResponseMetadataComputer : MetadataComputer<ProductPageResponse> by MetadataComputer.simple({
        RecordedMetadata(optionCount = it.product?.options?.size)
    })
}
