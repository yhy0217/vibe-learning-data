package com.faire.catalogs.product_option_3d_models.endpoint

import com.faire.catalogs.product_option_3d_models.persistence.queries.ProductOption3dModelQueries
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelProtoAdapter
import com.faire.catalogs.products.settings.Product3dModelsSettings.ENABLE_PRODUCT_3D_MODELS_260914
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.catalogs.GetPublishedProductOption3dModelResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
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
@TagProductArea(ProductArea.PRODUCT_PAGE)
@OpenForTesting
internal class GetPublishedProductOption3dModelAction @Inject internal constructor(
    private val productOption3dModelProtoAdapter: ProductOption3dModelProtoAdapter,
    private val settings: Settings,
    private val transactor: Transactor,
) : WebAction {
    @Get("/api/catalogs/3d-models/option/{productOptionToken}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @EndpointPriority(Priority.NORMAL)
    fun getPublishedProductOption3dModel(
        @PathParam("productOptionToken") productOptionToken: String,
    ): GetPublishedProductOption3dModelResponse {
        val validatedProductOptionToken = productOptionToken.toToken<PRODUCT_OPTION>()
        val productOption3dModel = transactor.callReplicaReadOnly { session ->
            ProductOption3dModelQueries.singleOrNullPublishedByProductOptionToken(
                session = session,
                productOptionToken = validatedProductOptionToken,
            )?.let { productOption3dModelProtoAdapter.toProto(session, it) }
        } ?: return GetPublishedProductOption3dModelResponse()

        val brandToken = productOption3dModel.brandToken ?: return GetPublishedProductOption3dModelResponse()
        if (!settings.get(brandToken.toToken(), ENABLE_PRODUCT_3D_MODELS_260914)) {
            return GetPublishedProductOption3dModelResponse()
        }

        return GetPublishedProductOption3dModelResponse(productOption3dModel = productOption3dModel)
    }
}
