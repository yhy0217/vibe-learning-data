package com.faire.catalogs.product_attribute_coverage.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_attribute_coverage.service.ProductAttributeCoverageService
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetProductAttributeCoverageSummaryBlockingServer
import com.faire.catalogs.proto.GetProductAttributeCoverageSummaryRequest
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.product.ProductAttributeCoverageSummaryResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

// TODO(UPM-464): Remove this RPC once the Product Attribute Coverage migration is complete.
@Singleton
@TagProductArea(ProductArea.FAIRE_PLUS)
@OpenForTesting
internal class GetProductAttributeCoverageSummaryAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productAttributeCoverageService: ProductAttributeCoverageService,
) : WebAction, CatalogsRPCServiceMigratingApisGetProductAttributeCoverageSummaryBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.NORMAL)
    override fun GetProductAttributeCoverageSummary(
        request: GetProductAttributeCoverageSummaryRequest,
    ): ProductAttributeCoverageSummaryResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken is required"
        }
        sessionDataProvider.getOrThrow().checkUserOfBrand(brandToken)

        val summary = productAttributeCoverageService.getSummary(brandToken)
        return ProductAttributeCoverageSummaryResponse(
            phase = summary.phase,
            numOfActiveProductOptionsMissingKeyAttribute = summary.numOfActiveProductOptionsMissingKeyAttributes,
            numOfActiveShopifyProductOptionsMissingKeyAttribute = summary.numOfActiveShopifyProductOptionsMissingKeyAttribute,
            bannerBodyText = summary.bannerBodyText,
            bannerCta = summary.bannerCta,
            bannerCtaLink = summary.faireBulkProductEditLink,
            bannerIcon = summary.bannerIcon,
            shopifyModalTitle = summary.shopifyModalTitle,
            shopifyModalBodyText = summary.shopifyModalBodyText,
            shopifyModalCta = summary.shopifyModalCta,
            shopifyModalCtaLink = summary.shopifyBulkProductEditLink,
            shopifyModalCancel = summary.shopifyModalCancel,
        )
    }
}
