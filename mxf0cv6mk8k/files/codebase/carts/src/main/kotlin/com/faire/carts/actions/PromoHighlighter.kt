package com.faire.carts.actions

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.isMarketEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2
import com.faire.proto.common.PromotionalEventType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PromoHighlighter @Inject constructor(
    private val dataLoader: DataLoader,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
) {
    fun highlight(brandCarts: List<BrandCartV2>): List<BrandCartV2> {
        val brandTokens = getHighlightedBrandTokens()
        return brandCarts.map { highlight(brandTokens, it) }
    }

    private fun highlight(highlightedBrandTokens: Set<Token<BRAND>>, brandCart: BrandCartV2): BrandCartV2 {
        val brandToken = brandCart.brandToken?.toToken<BRAND>()
        val shouldHighlight = brandToken in highlightedBrandTokens

        return brandCart.copy(
            isBrandHighlightedForPromotionalEvent = shouldHighlight,
            cartItems = brandCart.cartItems.mapValues { (_, cartItem) -> highlight(highlightedBrandTokens, cartItem) },
        )
    }

    private fun highlight(highlightedBrandTokens: Set<Token<BRAND>>, cartItem: CartItemV2): CartItemV2 {
        val brandToken = cartItem.brandToken?.toToken<BRAND>()
        val shouldHighlight = brandToken in highlightedBrandTokens

        return cartItem.copy(
            isHighlightedProductFromPromotionalEvent = shouldHighlight,
        )
    }

    private fun getHighlightedBrandTokens(): Set<Token<BRAND>> {
        val promotionalEvent = nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent
        val promotionalEventType = promotionalEvent?.type ?: return setOf()

        return if (promotionalEventType.isMarketEvent) {
            getFaireMarketBrandTokens(promotionalEvent, promotionalEventType)
        } else {
            setOf()
        }
    }

    private fun getFaireMarketBrandTokens(
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent?,
        promotionalEventType: PromotionalEventType,
    ): Set<Token<BRAND>> {
        return if (shouldLoadUpcomingPromosForMarket(promotionalEvent)) {
            dataLoader.getBrandTokensForEvent(promotionalEventType)
        } else {
            setOf()
        }
    }

    private fun shouldLoadUpcomingPromosForMarket(promotionalEvent: NullablePromotionalEvent.PromotionalEvent?): Boolean {
        if (promotionalEvent?.type == null) return false

        val isPreMarket = nextOrActivePromotionalEventFetcher.shouldLoadUpcomingPromos()
        return isPreMarket || promotionalEvent.isShowtimeForRetailer || nextOrActivePromotionalEventFetcher.isDarkReads()
    }

    interface DataLoader {
        fun getBrandTokensForEvent(promotionalEventType: PromotionalEventType): Set<Token<BRAND>>
    }
}
