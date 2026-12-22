package com.faire.carts.persistence

import com.faire.carts.CartItemGroupKey
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Fixes stale open-sizing style groups where item-level "saved for later" was applied to only
 * some sizes, leaving the rest active and below the product's per-style minimum order quantity --
 * this caused a false "below minimum order quantity" error at checkout.
 *
 * Iterates saved-for-later cart items rather than active ones, since saved-for-later is
 * comparatively rare, keeping the criteria() population -- and so the number of per-entity sibling
 * lookups -- much smaller than scanning every active open-sizing cart item. For each match, finds
 * active, positive-quantity, not-checked-out siblings in the same cart, brand cart, and open-sizing
 * style group, and collapses them to saved_for_later = true rather than guessing whether the
 * retailer wants the group reactivated instead. The matched saved-for-later item itself is already
 * in the desired state and is never updated.
 *
 * Groups siblings by the canonical CartItemGroupKey (product, English style name, customization
 * keys) used for open-sizing MOQ and saved-for-later consistency elsewhere, so this can't drift
 * from that logic. Style name is null/empty for products whose only variation dimension is size
 * (no separate color/style attribute) -- that's still a valid, matchable group key rather than a
 * reason to skip the product, since every option on such a product belongs to the same style.
 *
 * UpdateCartValidator.verifyOpenSizingSavedForLaterConsistency prevents any cart update from
 * creating a new mixed state going forward, so this backfill only needs to run once.
 */
@Singleton
@TagProductArea(ProductArea.CART)
@NeverNotify
internal class OpenSizingStaleSavedForLaterBackfill @Inject constructor() :
    YawnExposedEntityBackfill<DbCartItem, CART_ITEM>() {

    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbCartItem, *> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            val carts = join(cartItems.cart)
            val products = join(cartItems.product)
            addEq(carts.active, true)
            addEq(cartItems.savedForLater, true)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
            addGt(products.perStyleMinOrderQuantity, 0L)
        }
    }

    override fun backfill(session: WriteSession, entity: DbCartItem, dryRun: Boolean) {
        val sameProductCartItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, entity.cartToken)
            addEq(cartItems.brandCartToken, entity.brandCartToken)
            addEq(cartItems.productToken, entity.productToken)
            addEq(cartItems.hasPositiveQuantity, true)
            addIsNull(cartItems.checkedOutAt)
        }.list().filter { it.productCollectionToken == null }

        // TODO(BRA4-404): move onto CartItemGroupKeyFactory once the derived style key is fully rolled out.
        //  It stays on the pre-composed name for now because the switch is keyed on the session and a backfill
        //  has none, so routing it through the factory today would return this same value by a longer path.
        val styleNameByProductOption = ProductOptionLocalizedVariationFieldsQueries.getStyleNameByProductOptionTokens(
            session = session,
            productOptionTokens = sameProductCartItems.mapToSet { it.productOptionToken },
        )
        val customizationKeysByCartItem = ItemCustomizationQueries.findKeysByCartItemTokens(
            session = session,
            cartItemTokens = sameProductCartItems.mapToSet { it.token },
        )

        fun groupKeyFor(cartItem: DbCartItem): CartItemGroupKey {
            return CartItemGroupKey(
                productToken = cartItem.productToken,
                styleKey = styleNameByProductOption[cartItem.productOptionToken],
                cartItemCustomizationKeys = customizationKeysByCartItem[cartItem.token] ?: listOf(),
            )
        }

        val entityGroupKey = groupKeyFor(entity)

        val activeSiblings = sameProductCartItems.filter { sibling ->
            sibling.token != entity.token && !sibling.savedForLater && groupKeyFor(sibling) == entityGroupKey
        }
        if (activeSiblings.isEmpty()) {
            return
        }

        for (sibling in activeSiblings) {
            if (dryRun) {
                logger.info(
                    "Would mark cart item ${sibling.token} (product ${sibling.productToken}, " +
                        "styleKey ${entityGroupKey.styleKey}) saved_for_later = true",
                )
                continue
            }

            sibling.savedForLater = true
            session.update(sibling)
            logger.info(
                "Marked cart item ${sibling.token} (product ${sibling.productToken}, " +
                    "styleKey ${entityGroupKey.styleKey}) saved_for_later = true",
            )
        }
    }
}
