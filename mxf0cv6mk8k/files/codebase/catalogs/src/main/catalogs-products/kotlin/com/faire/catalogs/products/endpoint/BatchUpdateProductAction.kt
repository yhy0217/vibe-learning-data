package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.endpoint.ProductBatchUpdateApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisBatchUpdateProductBlockingServer
import com.faire.catalogs.proto.MigratingSubmitProductBatchUpdateRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.RecordedMetadata
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.UserRole
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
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
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class BatchUpdateProductAction @Inject constructor(
    private val productBatchUpdateApiHelper: ProductBatchUpdateApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisBatchUpdateProductBlockingServer {

    @Post("/api/catalogs/product/{brand_token}/batch-update")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.CRITICAL)
    @RecordProductsInfraHealthMetadata(
        request = SubmitProductBatchUpdateRequestMetadataComputer::class,
        response = MetadataComputer.Ignore::class,
    )
    @Deadline(2, TimeUnit.MINUTES)
    @DoNotLogRequest
    fun submitBatchProductUpdate(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @RequestBody request: SubmitProductBatchUpdateRequest,
    ): SubmitProductBatchUpdateResponse {
        return productBatchUpdateApiHelper.submitBatchProductUpdate(brandToken, request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.CRITICAL)
    @Deadline(2, TimeUnit.MINUTES)
    @DoNotLogRequest
    override fun BatchUpdateProduct(
        request: MigratingSubmitProductBatchUpdateRequest,
    ): SubmitProductBatchUpdateResponse {
        return submitBatchProductUpdate(
            brandToken = request.brandToken!!.toToken(),
            request = request.submitProductBatchUpdateRequest!!,
        )
    }

    internal object SubmitProductBatchUpdateRequestMetadataComputer :
        MetadataComputer<SubmitProductBatchUpdateRequest> by MetadataComputer.simple({ message ->
            RecordedMetadata(optionCount = message.products.sumOf { it.options.size })
        })
}
