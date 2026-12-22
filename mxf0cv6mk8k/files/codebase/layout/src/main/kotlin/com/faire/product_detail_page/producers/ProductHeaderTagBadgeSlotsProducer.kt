package com.faire.product_detail_page.producers

import com.faire.badges.BadgesService
import com.faire.badges.toBadgeServiceProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.pdp.producers.ProductHeaderTagBadgeSections.DEMAND_SIGNAL_BADGE_TYPES
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.scope.LegacyRenderingConfig.PRODUCT_DETAILS_PAGE_PRODUCT
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The badges behind the header tag row's two badge-sourced slots.
 *
 * The row renders one badge per spec section, but [BadgesService.getBadgesForProducts] lets every type
 * allowed in the request scope compete for a single display slot. PREVIOUSLY_ORDERED outranks every
 * demand signal, so a single shared fetch would return one displayable badge and silently drop the
 * other slot. Each slot is therefore fetched with its own types, leaving the display slot contested
 * only within that slot's section.
 */
internal data class ProductHeaderTagBadgeSlots(
    val demandSignals: BadgeList?,
    val previouslyOrdered: BadgeList?,
) {
    internal companion object {
        val EMPTY = ProductHeaderTagBadgeSlots(demandSignals = null, previouslyOrdered = null)
    }
}

/**
 * Layout's port reads the product from the replica through [WireCache] rather than opening its own
 * transaction, which is the same substitution [ProductBadgesProducer] makes. `LayoutProduct`'s
 * [toBadgeServiceProduct] populates the identical six fields the monolith's loader projected, so the
 * badge inputs are unchanged.
 */
@Singleton
internal class ProductHeaderTagBadgeSlotsProducer @Inject constructor(
    private val badgesService: BadgesService,
    private val wireCache: WireCache,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
        sessionData: SessionData,
    ): ProductHeaderTagBadgeSlots {
        // Gated here as well as in ProductHeaderTagBadgesProducer so control traffic pays for neither
        // the badge-data read nor the two badge fetches.
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return ProductHeaderTagBadgeSlots.EMPTY
        if (!PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)) return ProductHeaderTagBadgeSlots.EMPTY

        val product = wireCache.getProductsByTokens(listOf(productToken))[productToken]?.toBadgeServiceProduct()
            ?: return ProductHeaderTagBadgeSlots.EMPTY

        return ProductHeaderTagBadgeSlots(
            demandSignals = badgesOfTypes(product, DEMAND_SIGNAL_BADGE_TYPES),
            previouslyOrdered = badgesOfTypes(product, setOf(Badge.BadgeType.PREVIOUSLY_ORDERED)),
        )
    }

    private fun badgesOfTypes(
        product: BadgesService.Product,
        badgeTypes: Set<Badge.BadgeType>,
    ): BadgeList? {
        return badgesService.getBadgesForProductsOfTypes(
            products = listOf(product),
            renderingConfig = PRODUCT_DETAILS_PAGE_PRODUCT,
            badgeTypes = badgeTypes,
        ).entries.firstOrNull()?.value
    }
}
