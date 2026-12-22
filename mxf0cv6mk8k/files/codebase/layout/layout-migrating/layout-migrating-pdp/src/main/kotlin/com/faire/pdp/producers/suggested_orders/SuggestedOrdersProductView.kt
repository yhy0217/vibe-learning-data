package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product.SellingMethod

/**
 * Presentation data for the "Previously ordered" section, stripped of the runtime-specific product
 * proto so the shared assembly producer can run in both the monolith and the Layout service.
 * Producers emit null rather than an empty instance when the section's data loads are gated off,
 * so nothing pays for resolving it.
 *
 * [productName] is the catalog name of the product, used when a listing has no variant label of
 * its own so the reorder sheet can title that row. [productImages] are the product-level gallery
 * images used when an ordered option has no image of its own. [openSizingMinimumOrderQuantity] is
 * the per-style MOQ when the product sells in open sizing, and null otherwise.
 * [productMinimumOrderQuantity] is the product-level MOQ when it is greater than zero.
 * [allowsSalesWhenOutOfStock] is the brand selling the product past its stock, which the cart
 * honours by not holding any of its listings to their available units at all.
 * [hasCustomizations] counts retired customizations as well as live ones, since a retired one is
 * left on the product rather than deleted and is the only sign left that the product may have been
 * customizable back when one of these orders was placed.
 */
data class SuggestedOrdersProductView(
    val optionsByToken: Map<Token<PRODUCT_OPTION>, Listing.Option>,
    val prepacksByToken: Map<Token<PREPACK>, Listing.Prepack>,
    val productName: String,
    val productImages: List<Image>,
    val openSizingMinimumOrderQuantity: Long?,
    val productMinimumOrderQuantity: Long?,
    val allowsSalesWhenOutOfStock: Boolean,
    val hasCustomizations: Boolean,
) {
    /**
     * Something the retailer can add to cart, and how the catalog presents it today.
     *
     * The two kinds are not both product options. A prepack is bought as a unit, so the catalog
     * gives it an entry of its own whose token is the pack's — a prepack token, which add-to-cart
     * expands back into the pack's members. [tokenId] is the string that carries either, since the
     * wire contract and the cart both take them in the same field.
     *
     * Prices are already resolved for the requesting session's region rather than being the full
     * geo price list, so totals built from them match what the client renders.
     */
    sealed interface Listing {
        val tokenId: String

        /** @see SuggestedOrderOptionTitleResolver — comma-joined, unlike the catalog's own display name. */
        val displayName: String

        /** @see VariationsLabelResolver — the card's summary names a listing by this, not [displayName]. */
        val variationsLabel: String

        /** The session-localized non-size variation values, e.g. "Navy". */
        val styleName: String?

        /** Index within the style, so sizes render in listing order. */
        val sizeSortIndex: Int

        /** How this is sold, which decides the minimum the client has to meet. */
        val sellingMethod: SellingMethod?

        val wholesalePrice: FaireMoney?
        val retailPrice: FaireMoney?
        val images: List<Image>

        /** Null when stock is not tracked and any quantity can be ordered. */
        val availableUnits: Long?

        /** Null when no minimum of its own is carried. */
        val minimumOrderQuantity: Long?

        /**
         * How many units ship together, so an orderable quantity is a whole number of these. Null
         * when the catalog carries no case size and units can be ordered one at a time.
         *
         * The product holds this rather than the option: the option's own copy is filled in from
         * the product at serialization and goes stale in the wire cache, and the Layout replica
         * does not carry it on an option at all.
         */
        val caseSize: Long?

        /** False when it is still on the product but cannot be bought right now. */
        val isPurchasable: Boolean

        /**
         * True when it can only be bought inside a prepack. Applies to every option of a style
         * once any of them is sold in prepacks, so a size that predates the brand switching that
         * style over is still on the product but no longer orderable on its own.
         */
        val isNotForIndividualSale: Boolean

        val preorderShippingWindow: ShippingWindow?

        data class Option(
            val token: Token<PRODUCT_OPTION>,
            override val displayName: String,
            override val variationsLabel: String,
            override val styleName: String?,
            override val sizeSortIndex: Int,
            override val sellingMethod: SellingMethod?,
            override val wholesalePrice: FaireMoney?,
            override val retailPrice: FaireMoney?,
            override val images: List<Image>,
            override val availableUnits: Long?,
            override val minimumOrderQuantity: Long?,
            override val caseSize: Long?,
            override val isPurchasable: Boolean,
            override val isNotForIndividualSale: Boolean,
            override val preorderShippingWindow: ShippingWindow?,
        ) : Listing {
            override val tokenId: String
                get() = token.id
        }

        /**
         * A published prepack. Its price, stock and sale state are the catalog's aggregates over
         * the pack's members, so stock counts whole buyable packs rather than units.
         * [memberQuantities] is how many units of each member one pack contains, which is what
         * tells a previously ordered pack apart from one the brand has since rebuilt.
         */
        data class Prepack(
            val token: Token<PREPACK>,
            val memberQuantities: Map<Token<PRODUCT_OPTION>, Long>,
            override val displayName: String,
            override val variationsLabel: String,
            override val styleName: String?,
            override val wholesalePrice: FaireMoney?,
            override val retailPrice: FaireMoney?,
            override val images: List<Image>,
            override val availableUnits: Long?,
            override val minimumOrderQuantity: Long?,
            override val isPurchasable: Boolean,
            override val preorderShippingWindow: ShippingWindow?,
        ) : Listing {
            override val tokenId: String
                get() = token.id

            /** A pack is not one of a style's sizes, so it never sorts among them. */
            override val sizeSortIndex: Int = Int.MAX_VALUE

            override val sellingMethod: SellingMethod = SellingMethod.PREPACK

            /** A pack is exempt from the product's case size and is bought one pack at a time. */
            override val caseSize: Long = 1L

            /** A pack is the thing sold as a unit, so it is never the member locked out of sale. */
            override val isNotForIndividualSale: Boolean = false
        }
    }
}
