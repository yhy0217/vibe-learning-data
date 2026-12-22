// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.attribute_coverage

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.product.ProductAttributeCoverageSummaryResponse
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.Produces
import javax.ws.rs.core.MediaType

@Singleton
@Path("/api/brands/product-attribute-coverage")
@TagProductArea(ProductArea.FAIRE_PLUS)
internal class BrandProductAttributeCoverageApi @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productAttributeCoverageService: ProductAttributeCoverageService,
) {

    @Docs("Returns a brand's missing product attribute summary to help render banners to encourage brands to populate missing attributes.")
    @GET
    @Path("/summary")
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.NORMAL)
    @TagProductArea(ProductArea.FAIRE_PLUS)
    fun getProductAttributeCoverageSummaryForBrand(): ProductAttributeCoverageSummaryResponse {
        // Ensure that the brandToken is set in the user's session. We will only fetch data for that brand token.
        val userSession = sessionDataProvider.getOrThrow()
        val brandToken = userSession.brandToken ?: throw forbidden("User is not authorized")

        // productAttributeCoverageService will ensure the feature is enabled and it is a Faire+ brand. In these cases only the phase
        // field will be populated and the caller (FE) can behave appropriately.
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
