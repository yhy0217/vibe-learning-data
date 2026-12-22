package com.faire.carts

import com.faire.carts.CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820
import com.faire.carts.persistence.ProductOptionLocalizedVariationFieldsQueries
import com.faire.carts.persistence.StyleKeyCandidateQueries
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The one place a style key is chosen for open-sizing grouping.
 *
 * Every grouping caller resolves its keys here rather than reading a style off a product option, because a
 * group key is only meaningful against other keys built the same way. Two callers reading different sources,
 * or the same source either side of the switch, would split one style into two groups and under-count the
 * product's minimum order quantity.
 *
 * Callers still build [CartItemGroupKey] themselves: the product token, customizations and shipping window
 * come from whatever shape each caller holds, and only the style key needs agreeing on.
 *
 * Each caller passes its own `legacyStyleNamesByProductOptionToken`, the value it grouped on before this
 * class existed, and gets exactly that map back while the switch is off. Those values are not all the same --
 * the retrieval path grouped on localized text, the update path on the English name -- so a single legacy
 * source here would change grouping for some callers with the switch still off, which is what the switch
 * exists to prevent.
 */
@Singleton
internal class CartItemGroupKeyFactory @Inject constructor(
    private val cartsCartProductLoader: CartsCartProductLoader,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) {
    /** Style keys for the retrieval path, served from the style key cache. */
    fun styleKeysForRetrieval(
        legacyStyleNamesByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        if (!isEnabled()) {
            return legacyStyleNamesByProductOptionToken
        }

        val candidates = cartsCartProductLoader.getStyleKeyCandidates(legacyStyleNamesByProductOptionToken.keys)
        return legacyStyleNamesByProductOptionToken.keys.associateWith { candidates[it]?.styleKey }
    }

    /**
     * Style keys for callers that already hold a session, read straight from it.
     *
     * These callers stay off the cache deliberately: they run inside an open write session, and a cache miss
     * loads through its own read-only transaction, which would nest one inside the other.
     */
    fun styleKeysFromSession(
        session: ReadSession,
        legacyStyleNamesByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        if (!isEnabled()) {
            return legacyStyleNamesByProductOptionToken
        }

        val candidates = StyleKeyCandidateQueries.getByProductOptionTokens(
            session = session,
            productOptionTokens = legacyStyleNamesByProductOptionToken.keys,
        )
        return legacyStyleNamesByProductOptionToken.keys.associateWith { candidates[it]?.styleKey }
    }

    /**
     * [styleKeysFromSession], with the legacy style name for [productOptionTokens] loaded from
     * `product_option_localized_variation_fields`, then overridden by the request-side English style name in
     * [productOptionTokenToProductOptions] for every option present there -- including one whose row hasn't
     * replicated yet, e.g. one just added in this request. Without this, such an option's style key would
     * resolve to null and fail to match its siblings.
     */
    fun styleKeysFromSessionWithEnglishStyleNameOverride(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        return styleKeysFromSession(
            session = session,
            legacyStyleNamesByProductOptionToken = ProductOptionLocalizedVariationFieldsQueries
                .getStyleNameByProductOptionTokens(
                    session = session,
                    productOptionTokens = productOptionTokens + productOptionTokenToProductOptions.keys,
                ) + productOptionTokenToProductOptions.mapValues { it.value.englishStyleName },
        )
    }

    /**
     * Resolved off the session rather than the product because every cart read and update passes through
     * here and a per-product lookup is too slow for that path. It also makes the value stable for the
     * request, so a single comparison can never span both sides of the switch.
     *
     * False without a session, which is why jobs and backfills stay on the pre-composed style name until
     * they are migrated separately.
     */
    private fun isEnabled(): Boolean {
        val sessionData = sessionDataProvider.get() ?: return false
        return settings.get(sessionData, ENABLE_VARIATION_BASED_OPTION_STYLES_260820)
    }
}
