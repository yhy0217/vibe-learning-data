package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedRequiredToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.ReturnabilityUpdater
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisUpdateNonReturnabilityBlockingServer
import com.faire.catalogs.proto.MigratingIgnoreProductNonReturnabilityRequest
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer.Companion.map
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.IgnoreProductNonReturnabilityRequest
import com.faire.proto.data.IgnoreProductNonReturnabilityResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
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
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class UpdateNonReturnabilityAction @Inject constructor(
    private val returnabilityUpdater: ReturnabilityUpdater,
) : WebAction, CatalogsRPCServiceMigratingApisUpdateNonReturnabilityBlockingServer {
    @Post("/api/catalogs/product/{product_token}/update-non-returnability")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    @RecordProductsInfraHealthMetadata(
        request = MetadataComputer.Ignore::class,
        response = IgnoreProductNonReturnabilityResponseMetadataComputer::class,
    )
    fun updateNonReturnability(
        @PathParam("product_token") productToken: String,
        @RequestBody request: IgnoreProductNonReturnabilityRequest,
    ): IgnoreProductNonReturnabilityResponse {
        return UpdateNonReturnability(
            request = MigratingIgnoreProductNonReturnabilityRequest(
                productToken = productToken,
                ignoreProductNonReturnabilityRequest = request,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    override fun UpdateNonReturnability(
        request: MigratingIgnoreProductNonReturnabilityRequest,
    ): IgnoreProductNonReturnabilityResponse {
        val updatedProduct = returnabilityUpdater.updateNonReturnability(
            productToken = request.productToken.toValidatedRequiredToken<PRODUCT>(),
            ignoredReason = request.ignoreProductNonReturnabilityRequest!!.ignoredReason,
        )
        return IgnoreProductNonReturnabilityResponse(updatedProduct)
    }

    internal object IgnoreProductNonReturnabilityResponseMetadataComputer :
        MetadataComputer<IgnoreProductNonReturnabilityResponse> by MetadataComputer.Product.map({ it.product })
}
