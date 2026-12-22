package com.faire.catalogs.product_change_history.endpoint

import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryAccessValidator
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistorySummaryReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetProductChangeHistorySummaryResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PAGE_SIZE = 20

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@OpenForTesting
internal class GetProductChangeHistorySummaryAction @Inject constructor(
    private val productChangeHistoryAccessValidator: ProductChangeHistoryAccessValidator,
    private val productChangeHistorySummaryReader: ProductChangeHistorySummaryReader,
) : WebAction {

    /**
     * Retrieves a summary of change history for a specific product within a brand.
     * Gated to only users with MANAGE_BRAND_USERS capability given that this endpoint exposes
     * names of account users who made changes to the product.
     */
    @Get("/api/catalogs/brand/{brand_token}/product/{product_token}/change-history-summary")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS, CapabilityEnum.MANAGE_BRAND_USERS])
    @EndpointPriority(priority = Priority.LOW)
    fun getProductChangeHistorySummary(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @QueryParam("max_version_id") maxVersionId: String? = null,
        @QueryParam("max_changed_at_timestamp") maxChangedAtTimestamp: Long? = null,
        @QueryParam("page_size") pageSize: Int = DEFAULT_PAGE_SIZE,
    ): GetProductChangeHistorySummaryResponse {
        productChangeHistoryAccessValidator.validateUserAccessToProductChangeHistory(
            brandToken = brandToken,
            productToken = productToken,
        )

        requireRequest((maxVersionId == null) == (maxChangedAtTimestamp == null)) {
            "Either both max_version_id and max_changed_at_timestamp should be provided, or neither."
        }

        return productChangeHistorySummaryReader.getProductChangeHistorySummary(
            productToken = productToken,
            maxVersionId = maxVersionId,
            maxChangedAtTimestamp = maxChangedAtTimestamp,
            pageSize = pageSize,
        )
    }
}
