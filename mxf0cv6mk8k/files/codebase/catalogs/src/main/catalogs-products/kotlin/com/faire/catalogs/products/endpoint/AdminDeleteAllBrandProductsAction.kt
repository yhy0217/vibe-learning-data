package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.jobs.DeleteAllBrandProductsJob
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisAdminDeleteAllProductsForBrandAsyncBlockingServer
import com.faire.catalogs.proto.DeleteAllProductsForBrandRequest
import com.faire.catalogs.proto.DeleteAllProductsForBrandResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.product.ProductCreationSourceTracker
import com.faire.proto.admin.DeleteAllProductsResponse
import com.faire.proto.data.Product.CreatedWith.ADMIN
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.requireRequestNotNull
import misk.web.Delete
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class AdminDeleteAllBrandProductsAction @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
) : WebAction, CatalogsRPCServiceMigratingApisAdminDeleteAllProductsForBrandAsyncBlockingServer {

    @Delete("/api/catalogs/brand/{brand_token}/all-products/inventory")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @TagProductArea(ProductArea.PRODUCTS_API)
    fun deleteAllProducts(
        @PathParam("brand_token") brandToken: String,
    ): DeleteAllProductsResponse {
        val changeSource = productCreationSourceTracker.getSourceForCurrentUserWith(ADMIN)
        jobPublisher.publish(DeleteAllBrandProductsJob(brandToken.toToken(), changeSource))
        return DeleteAllProductsResponse(jobSubmitted = true)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @LogRequest
    override fun AdminDeleteAllProductsForBrandAsync(
        request: DeleteAllProductsForBrandRequest,
    ): DeleteAllProductsForBrandResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }

        deleteAllProducts(brandToken.id)
        return DeleteAllProductsForBrandResponse()
    }
}
