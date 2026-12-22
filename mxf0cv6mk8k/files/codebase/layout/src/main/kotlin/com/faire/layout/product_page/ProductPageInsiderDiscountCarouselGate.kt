package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutComposerHelper
import com.faire.layout.product_page.ProductPageInsiderDiscountCarouselProductsResolver.InsiderDiscountCarouselProducts
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.CoreInsiderMembershipStateService.Companion.ACTIVE_INSIDER_MEMBERSHIP_STATES
import com.faire.retailers.insider.HighlightMaooDiscountsExperimentResolver
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductPageInsiderDiscountCarouselGate @Inject constructor(
    private val settings: Settings,
    private val insiderEligibilityService: CoreInsiderEligibilityService,
    private val layoutComposerHelper: LayoutComposerHelper,
    private val productsResolver: ProductPageInsiderDiscountCarouselProductsResolver,
) {
    fun evaluate(context: LayoutCompilerContext): Result? {
        if (context.sessionData.isLoggedOut) return null

        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        val productToken = context.identifier?.toToken<PRODUCT>() ?: return null
        val retailerToken = context.retailerTokenOptional ?: return null
        val requestId = context.requestId ?: return null
        val brandToken = context.product?.brandToken?.toToken<BRAND>() ?: return null

        if (context.typedRequest<ProductPageLayoutRequest>()?.isSDUI != true) return null

        if (layoutComposerHelper.isFaireDirectLinkOrBrandPreviewing() ||
            layoutComposerHelper.hasRelationship(retailerToken, brandToken)
        ) {
            return null
        }

        val latestMembershipState = context.retailer?.latestMembershipState
        if (!hasInsiderEligibility(retailerToken, latestMembershipState)) return null

        val products = productsResolver.resolveCarouselProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            productToken = productToken,
            requestId = requestId,
        ) ?: return null
        val carouselTakesSlot =
            settings.get(
                retailerSessionData,
                HighlightMaooDiscountsExperimentResolver.highlightMaooDiscountsExperiment(latestMembershipState),
            )

        return Result(
            products = products,
            carouselTakesSlot = carouselTakesSlot,
        )
    }

    private fun hasInsiderEligibility(
        retailerToken: Token<RETAILER>,
        latestMembershipState: Membership.State?,
    ): Boolean {
        return latestMembershipState in ACTIVE_INSIDER_MEMBERSHIP_STATES ||
            insiderEligibilityService.hasEligibleMembership(retailerToken)
    }

    data class Result(
        val products: InsiderDiscountCarouselProducts,
        val carouselTakesSlot: Boolean,
    )
}
