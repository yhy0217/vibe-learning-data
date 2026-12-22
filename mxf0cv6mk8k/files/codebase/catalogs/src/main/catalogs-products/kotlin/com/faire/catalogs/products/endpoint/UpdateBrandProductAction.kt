package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.UpdateBrandProductMigratingAction
import com.faire.catalogs.products.endpoint.ProductUpdateApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisUpdateBrandProductBlockingServer
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer.Companion.map
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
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
internal class UpdateBrandProductAction @Inject constructor(
    private val productUpdateApiHelper: ProductUpdateApiHelper,
) : WebAction, UpdateBrandProductMigratingAction, CatalogsRPCServiceMigratingApisUpdateBrandProductBlockingServer {
    // TODO this should be `@Patch` with update masks
    @Post("/api/catalogs/brand/products/update")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @LogResponse
    @LogRequest
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @Deadline(2, TimeUnit.MINUTES)
    @EndpointPriority(priority = Priority.CRITICAL)
    @RecordProductsInfraHealthMetadata(
        request = UpdateBrandProductRequestMetadataComputer::class,
        response = UpdateBrandProductResponseMetadataComputer::class,
    )
    override fun updateBrandProductUpdate(
        @RequestBody request: UpdateBrandProductRequest,
    ): UpdateBrandProductResponse = UpdateBrandProduct(request)

    @BackendAccess
    @LogResponse
    @LogRequest
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @Deadline(2, TimeUnit.MINUTES)
    @EndpointPriority(priority = Priority.CRITICAL)
    @RecordProductsInfraHealthMetadata(
        request = UpdateBrandProductRequestMetadataComputer::class,
        response = UpdateBrandProductResponseMetadataComputer::class,
    )
    override fun UpdateBrandProduct(request: UpdateBrandProductRequest): UpdateBrandProductResponse {
        return productUpdateApiHelper.updateBrandProductUpdate(request)
    }

    internal object UpdateBrandProductRequestMetadataComputer :
        MetadataComputer<UpdateBrandProductRequest> by MetadataComputer.BrandProductUpdate.map({ it.product })

    internal object UpdateBrandProductResponseMetadataComputer :
        MetadataComputer<UpdateBrandProductResponse> by MetadataComputer.Product.map({ it.product })
}
