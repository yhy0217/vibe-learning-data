package com.faire.catalogs.product_change_history.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryAccessValidator
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistoryVersionReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetProductChangeHistoryVersionResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@OpenForTesting
internal class GetProductChangeHistoryVersionAction @Inject constructor(
    private val productChangeHistoryAccessValidator: ProductChangeHistoryAccessValidator,
    private val productChangeHistoryVersionReader: ProductChangeHistoryVersionReader,
) : WebAction {

    /**
     * Retrieves a specific version of a product's change history.
     * Gated to only users with MANAGE_BRAND_USERS capability given that this endpoint exposes
     * names of account users who made changes to the product.
     */
    @Get("/api/catalogs/brand/{brand_token}/product/{product_token}/change-history/{version_id}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS, CapabilityEnum.MANAGE_BRAND_USERS])
    @EndpointPriority(priority = Priority.LOW)
    fun getProductChangeHistoryVersion(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @PathParam("version_id") versionId: String,
    ): GetProductChangeHistoryVersionResponse {
        productChangeHistoryAccessValidator.validateUserAccessToProductChangeHistory(
            brandToken = brandToken,
            productToken = productToken,
        )

        return productChangeHistoryVersionReader.getProductChangeHistoryVersion(
            brandToken = brandToken,
            productToken = productToken,
            versionId = versionId,
        )
    }
}
