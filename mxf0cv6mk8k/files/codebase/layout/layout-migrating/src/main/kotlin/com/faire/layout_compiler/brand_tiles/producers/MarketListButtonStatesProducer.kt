package com.faire.layout_compiler.brand_tiles.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.LayoutSetting
import com.faire.layout.MarketSpecialsRecommenderHelper
import com.faire.layout_compiler.brand_tiles.producers.BrandTokenForBrandTileProducer.BrandTokensForBrandTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.MarketListButtonState
import com.faire.proto.data.Retailer
import com.faire.retailers.boards.RetailerMarketListBrandFetcher
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the market list button state for each brand tile.
 *
 * On brand-first category pages where the market list filter is active and a promotional event
 * is running, each brand is mapped to ON_MARKET_LIST or NOT_ON_MARKET_LIST based on the
 * retailer's saved market list. In all other cases, the state is HIDE_BUTTON (button not shown).
 *
 * [LayoutSetting.ENABLE_MARKET_LIST_BUTTON_260914] gates the whole feature: when it is off every
 * brand resolves to HIDE_BUTTON, which hides the button on every client without a client release.
 */
@Singleton
class MarketListButtonStatesProducer @Inject internal constructor(
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val retailerMarketListBrandFetcher: RetailerMarketListBrandFetcher,
    private val settings: Settings,
) : Producer {

    @Produces
    fun produces(
        @BrandTokensForBrandTiles brandTokens: Set<Token<BRAND>>,
        retailer: Retailer?,
        renderingConfigContext: RenderingConfigContext?,
        sessionData: SessionData,
    ): Map<Token<BRAND>, MarketListButtonState> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return brandTokens.allHidden()

        if (!settings.get(retailerSessionData, LayoutSetting.ENABLE_MARKET_LIST_BUTTON_260914)) {
            return brandTokens.allHidden()
        }

        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return brandTokens.allHidden()

        val browseContext = renderingConfigContext?.browseContext ?: return brandTokens.allHidden()

        if (!browseContext.isBrandFirstCategory) return brandTokens.allHidden()

        if (browseContext.filterKeys.none { it in MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS }) {
            return brandTokens.allHidden()
        }

        val eventType = nextOrActivePromotionalEventFetcher
            .getNextOrActive(RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken))
            .promotionalEvent?.type ?: return brandTokens.allHidden()

        val brandsInList = retailerMarketListBrandFetcher.getBrandTokens(retailerToken, eventType)

        return brandTokens.associateWith { token ->
            if (token in brandsInList) {
                MarketListButtonState.ON_MARKET_LIST
            } else {
                MarketListButtonState.NOT_ON_MARKET_LIST
            }
        }
    }

    private fun Set<Token<BRAND>>.allHidden(): Map<Token<BRAND>, MarketListButtonState> =
        associateWith { MarketListButtonState.HIDE_BUTTON }
}
