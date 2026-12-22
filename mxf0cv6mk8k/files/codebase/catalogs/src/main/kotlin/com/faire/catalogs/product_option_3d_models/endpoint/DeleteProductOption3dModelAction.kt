package com.faire.catalogs.product_option_3d_models.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelDeleter
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.catalogs.DeleteProductOption3dModelResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
@OpenForTesting
internal class DeleteProductOption3dModelAction @Inject internal constructor(
    private val productOption3dModelDeleter: ProductOption3dModelDeleter,
    private val writeSession: ProductOption3dModelWriteSession,
) : WebAction {
    @Delete("/api/catalogs/3d-models/{token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    fun deleteProductOption3dModel(
        @PathParam("token") token: String,
    ): DeleteProductOption3dModelResponse {
        val validatedToken = token.toToken<PRODUCT_OPTION_3D_MODEL>()
        productOption3dModelDeleter.softDelete(
            brandToken = writeSession.sessionBrandTokenForWrite(),
            modelToken = validatedToken,
        )
        return DeleteProductOption3dModelResponse(token = validatedToken.id)
    }
}
