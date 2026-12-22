package com.faire.catalogs.product_option_3d_models.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_option_3d_models.service.GenerateProductOption3dModelRequestValidator
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelGenerator
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.catalogs.GenerateProductOption3dModelRequest
import com.faire.proto.catalogs.GenerateProductOption3dModelResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
@OpenForTesting
internal class GenerateProductOption3dModelAction @Inject internal constructor(
    private val productOption3dModelGenerator: ProductOption3dModelGenerator,
    private val writeSession: ProductOption3dModelWriteSession,
) : WebAction {
    @Post("/api/catalogs/3d-models/option/{productOptionToken}/generate")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    @EnableInputValidation
    @LogRequest
    fun generateProductOption3dModel(
        @PathParam("productOptionToken") productOptionToken: String,
        @RequestBody request: GenerateProductOption3dModelRequest,
    ): GenerateProductOption3dModelResponse {
        val validatedProductOptionToken = productOptionToken.toToken<PRODUCT_OPTION>()
        return GenerateProductOption3dModelResponse(
            productOption3dModel = productOption3dModelGenerator.generate(
                brandToken = writeSession.requireBrandTokenForOption(validatedProductOptionToken),
                productOptionToken = validatedProductOptionToken,
                views = GenerateProductOption3dModelRequestValidator.validate(request),
            ),
        )
    }
}
