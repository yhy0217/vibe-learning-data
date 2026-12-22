package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.endpoint.ProductCreateApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisCreateBrandProductBlockingServer
import com.faire.core.logging.DoNotLogRequest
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
import com.faire.proto.data.CreateBrandProductRequest
import com.faire.proto.data.CreateBrandProductResponse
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
internal class CreateBrandProductAction @Inject constructor(
    private val productCreateApiHelper: ProductCreateApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisCreateBrandProductBlockingServer {
    @Post("/api/catalogs/brand/products/create")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @LogResponse
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.CRITICAL)
    @RecordProductsInfraHealthMetadata(
        request = CreateBrandProductRequestMetadataComputer::class,
        response = CreateBrandProductResponseMetadataComputer::class,
    )
    @Deadline(time = 2, timeUnit = TimeUnit.MINUTES)
    @DoNotLogRequest
    fun createBrandProduct(
        @RequestBody request: CreateBrandProductRequest,
    ): CreateBrandProductResponse = CreateBrandProduct(request)

    @BackendAccess
    @LogResponse
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.CRITICAL)
    @RecordProductsInfraHealthMetadata(
        request = CreateBrandProductRequestMetadataComputer::class,
        response = CreateBrandProductResponseMetadataComputer::class,
    )
    @Deadline(time = 2, timeUnit = TimeUnit.MINUTES)
    @DoNotLogRequest
    override fun CreateBrandProduct(
        request: CreateBrandProductRequest,
    ): CreateBrandProductResponse = productCreateApiHelper.createProduct(request)

    internal object CreateBrandProductRequestMetadataComputer :
        MetadataComputer<CreateBrandProductRequest> by MetadataComputer.BrandProductUpdate.map({ it.product })

    internal object CreateBrandProductResponseMetadataComputer :
        MetadataComputer<CreateBrandProductResponse> by MetadataComputer.Product.map({ it.product })
}
