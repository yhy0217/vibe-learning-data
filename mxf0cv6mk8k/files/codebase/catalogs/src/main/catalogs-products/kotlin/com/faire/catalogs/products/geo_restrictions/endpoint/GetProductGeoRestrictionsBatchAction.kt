package com.faire.catalogs.products.geo_restrictions.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionsService
import com.faire.catalogs.products.ProductBatchGetRequestValidator
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toTokenOrNull
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.GetProductGeoRestrictionsBatchRequest
import com.faire.proto.products.GetProductGeoRestrictionsBatchResponse
import com.faire.proto.products.ProductGeoRestrictions
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Lets the bulk editor load country availability for a whole page without issuing a request per row.
 * A session must have a brand or an edit-as brand. Unknown or foreign products fail the whole batch
 * so a missing product can't be mistaken for an unrestricted one.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
@OpenForTesting
internal class GetProductGeoRestrictionsBatchAction @Inject constructor(
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val sessionDataProvider: SessionDataProvider,
    private val productGeoRestrictionsService: ProductGeoRestrictionsService,
) : WebAction {
    @Post("/api/catalogs/product-geo-restrictions/get")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.LOW)
    @DoNotLogRequest
    fun getProductGeoRestrictionsBatch(
        @RequestBody request: GetProductGeoRestrictionsBatchRequest,
    ): GetProductGeoRestrictionsBatchResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken ?: throw forbidden()
        // Count tokens before deduplication to preserve the same request bound as the lead-time column.
        ProductBatchGetRequestValidator.requireProductTokensWithinLimit(request.productTokens)
        val productTokens = request.productTokens.mapToSet {
            requireRequestNotNull(it.toTokenOrNull<PRODUCT>()) { "productTokens" }
        }
        authorizationHelper.checkCallerAccessToAllProducts(brandToken, productTokens)
        val restrictionsByProduct = productGeoRestrictionsService.getActiveGeoRestrictionsForProducts(productTokens)
        return GetProductGeoRestrictionsBatchResponse(
            geoRestrictionsByProductToken = restrictionsByProduct.entries.associate {
                it.key.id to ProductGeoRestrictions(geoRestrictions = it.value)
            },
        )
    }
}
