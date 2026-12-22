package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.endpoint.ProductBatchApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetBatchProductsBlockingServer
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer.Companion.summedCollectionOf
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.UserRole
import com.faire.proto.products.GetProductsBatchRequest
import com.faire.proto.products.GetProductsBatchResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetProductsBatchAction @Inject constructor(
    private val productBatchApiHelper: ProductBatchApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisGetBatchProductsBlockingServer {
    @Get("/api/catalogs/v2/product/batch")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @RecordProductsInfraHealthMetadata(
        request = MetadataComputer.Ignore::class,
        response = GetProductsBatchResponseMetadataComputer::class,
    )
    fun getBatchProducts(
        @QueryParam("product_token") productTokens: List<String> = listOf(),
        @QueryParam("include_creation_source") includeCreationSource: Boolean = false,
    ): GetProductsBatchResponse {
        // backwards compatibility with backend which doesn't fail when productToken isn't provided
        if (productTokens.isEmpty()) {
            return GetProductsBatchResponse(products = listOf())
        }

        return GetBatchProducts(
            GetProductsBatchRequest(
                tokens = productTokens,
                includeCreationSource = includeCreationSource,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @LogRequest
    override fun GetBatchProducts(request: GetProductsBatchRequest): GetProductsBatchResponse {
        return GetProductsBatchResponse(
            products = productBatchApiHelper.getProducts(
                productTokens = request.tokens.mapNotNull { it.toTokenOrNull<PRODUCT>() },
                includeCreationSource = request.includeCreationSource ?: false,
            ),
        )
    }

    internal object GetProductsBatchResponseMetadataComputer :
        MetadataComputer<GetProductsBatchResponse> by MetadataComputer.Product.summedCollectionOf({ it.products })
}
