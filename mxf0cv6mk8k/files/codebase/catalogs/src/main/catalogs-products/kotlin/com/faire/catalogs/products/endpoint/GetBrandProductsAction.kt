package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.GetBrandProductsMigratingAction
import com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetBrandProductsBlockingServer
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer.Companion.summedCollectionOf
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.UserRole
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@OpenForTesting
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class GetBrandProductsAction @Inject constructor(
    private val getBrandProductsApiHelper: GetBrandProductsApiHelper,
) : WebAction, GetBrandProductsMigratingAction, CatalogsRPCServiceMigratingApisGetBrandProductsBlockingServer {

    @Post("/api/catalogs/brand/products/search")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @EndpointPriority(priority = Priority.LOW)
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @RecordProductsInfraHealthMetadata(
        request = MetadataComputer.Ignore::class,
        response = GetBrandProductsResponseMetadataComputer::class,
    )
    @DoNotLogRequest
    override fun getBrandProducts(@RequestBody request: GetBrandProductsRequest): GetBrandProductsResponse {
        return GetBrandProducts(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @EndpointPriority(priority = Priority.LOW)
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @DoNotLogRequest
    override fun GetBrandProducts(request: GetBrandProductsRequest): GetBrandProductsResponse {
        return getBrandProductsApiHelper.getBrandProducts(request)
    }

    internal object GetBrandProductsResponseMetadataComputer :
        MetadataComputer<GetBrandProductsResponse> by MetadataComputer.Product.summedCollectionOf({ it.products })
}
