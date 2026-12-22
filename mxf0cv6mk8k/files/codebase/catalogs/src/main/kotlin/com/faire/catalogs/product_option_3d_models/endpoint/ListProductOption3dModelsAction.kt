package com.faire.catalogs.product_option_3d_models.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_option_3d_models.persistence.queries.ProductOption3dModelQueries
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelProtoAdapter
import com.faire.catalogs.products.settings.Product3dModelsSettings.ENABLE_PRODUCT_3D_MODELS_260914
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.OwningBrandCache
import com.faire.product.ProductOwnershipChecker
import com.faire.proto.catalogs.ListProductOption3dModelsResponse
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

private const val MAX_PRODUCT_OPTION_3D_MODELS_PER_PRODUCT = 500

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
@OpenForTesting
internal class ListProductOption3dModelsAction @Inject internal constructor(
    private val owningBrandCache: OwningBrandCache,
    private val productOption3dModelProtoAdapter: ProductOption3dModelProtoAdapter,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val transactor: Transactor,
) : WebAction {
    @Get("/api/catalogs/3d-models/product/{productToken}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    fun listProductOption3dModels(
        @PathParam("productToken") productToken: String,
    ): ListProductOption3dModelsResponse {
        val validatedProductToken = productToken.toToken<PRODUCT>()
        val sessionData = sessionDataProvider.getOrThrow()
        productOwnershipChecker.checkProductOwner(sessionData, validatedProductToken)

        val brandToken = owningBrandCache.getOwningBrand(validatedProductToken)
        if (!settings.get(brandToken, ENABLE_PRODUCT_3D_MODELS_260914)) {
            return ListProductOption3dModelsResponse()
        }

        val productOption3dModels = transactor.callReplicaReadOnly { session ->
            ProductOption3dModelQueries.findByProductToken(
                session = session,
                productToken = validatedProductToken,
                maxResults = MAX_PRODUCT_OPTION_3D_MODELS_PER_PRODUCT,
            ).map { productOption3dModelProtoAdapter.toProto(session, it) }
        }
        return ListProductOption3dModelsResponse(productOption3dModels = productOption3dModels)
    }
}
