package com.faire.catalogs.products.certifications.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.BrandProductsUSMCACertificationJob
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.BulkUSMCACertificationResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class BulkUSMCAProductCertificationAction @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Suppress("EndpointBodyShouldExtendMessage")
    @Docs(
        """
    Bulk creates USMCA ProductCertification entities for all a brand's eligible products.
    This endpoint finds all brand products with made-in countries set as USA/Canada/Mexico
    and marks them as USMCA compliant.
      """,
    )
    @Post("/api/catalogs/v2/brand/{brand_token}/usmca-certifications-bulk")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.ADMIN, UserRole.MAKER])
    @EndpointPriority(priority = Priority.NORMAL)
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun applyBulkUSMCACertification(
        @PathParam("brand_token") brandTokenString: String,
    ): BulkUSMCACertificationResponse {
        val brandToken = brandTokenString.toToken<TokenType.BRAND>()
        if (!sessionDataProvider.getOrThrow().isUserOf(brandToken)) throw forbidden()

        jobPublisher.publish(BrandProductsUSMCACertificationJob(brandToken = brandToken))

        return BulkUSMCACertificationResponse()
    }
}
