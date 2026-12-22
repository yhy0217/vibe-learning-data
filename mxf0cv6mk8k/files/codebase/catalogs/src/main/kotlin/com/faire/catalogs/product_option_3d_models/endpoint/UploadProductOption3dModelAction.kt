package com.faire.catalogs.product_option_3d_models.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.GLB_CONTENT_TYPE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.OCTET_STREAM_CONTENT_TYPE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelUploader
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.extractors.RawRequestBody
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.catalogs.UploadProductOption3dModelResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestContentType
import misk.web.RequestHeaders
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import okio.BufferedSource

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
@OpenForTesting
internal class UploadProductOption3dModelAction @Inject internal constructor(
    private val productOption3dModelUploader: ProductOption3dModelUploader,
    private val writeSession: ProductOption3dModelWriteSession,
) : WebAction {
    @Post("/api/catalogs/3d-models/option/{productOptionToken}")
    @RequestContentType(GLB_CONTENT_TYPE, OCTET_STREAM_CONTENT_TYPE)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    @DoNotLogRequest
    fun uploadProductOption3dModel(
        @PathParam("productOptionToken") productOptionToken: String,
        @RawRequestBody glbBody: BufferedSource,
        @RequestHeaders headers: Headers,
    ): UploadProductOption3dModelResponse {
        val validatedProductOptionToken = productOptionToken.toToken<PRODUCT_OPTION>()
        return UploadProductOption3dModelResponse(
            productOption3dModel = productOption3dModelUploader.upload(
                brandToken = writeSession.requireBrandTokenForOption(validatedProductOptionToken),
                productOptionToken = validatedProductOptionToken,
                glbBody = glbBody,
                contentType = headers["Content-Type"],
            ),
        )
    }
}
