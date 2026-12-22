package com.faire.catalogs.products.admin.endpoint

import com.faire.api.common.toValidatedRequiredToken
import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.mapper.transformation.ProductNameShorteningClient
import com.faire.proto.ai_bridge.ProductNameShorteningRequest
import com.faire.proto.ai_bridge.ProductNameShorteningResponse
import com.faire.proto.data.UserRole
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
 * Admin Product Summarizer endpoint backed by Portkey.
 *
 * Replaces `POST /api/ai-bridge/admin/flow/product-name-shortening` so the admin UI can keep
 * working after ai-bridge is shut down. Request/response protos are unchanged.
 */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CSV_IMPORT)
internal class AdminProductNameShorteningAction @Inject constructor(
    private val productNameShorteningClient: ProductNameShorteningClient,
) : WebAction {

    @Post("/api/catalogs/admin/product-name-shortening")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.DEFAULT_EMPLOYEE])
    @LogRequest
    fun shortenProductName(
        @RequestBody request: ProductNameShorteningRequest,
    ): ProductNameShorteningResponse {
        requireRequest(!request.productName.isNullOrBlank()) { "productName cannot be null or empty" }
        requireRequest(!request.brandName.isNullOrBlank()) { "brandName cannot be null or empty" }
        requireRequest(!request.runId.isNullOrBlank()) { "runId cannot be null or empty" }
        // Validate brand token shape for API compatibility with the former ai-bridge endpoint.
        request.brandToken.toValidatedRequiredToken<BRAND>()

        val result = productNameShorteningClient.shortenProductName(
            productName = request.productName!!.trim(),
            brandName = request.brandName!!,
            termsToOmit = request.termsToOmit,
        )

        return ProductNameShorteningResponse(
            originalProductName = result.originalProductName,
            shortenedProductName = result.shortenedProductName,
            isSuccessful = result.isSuccessful,
            originalProductNameLength = result.originalProductName.length,
            shortenedProductNameLength = result.shortenedProductName.length,
        )
    }
}
