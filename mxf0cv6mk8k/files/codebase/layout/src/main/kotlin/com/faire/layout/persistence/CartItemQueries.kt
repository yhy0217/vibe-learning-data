package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.filterNotNullValues
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.sql.JoinType
import org.joda.money.CurrencyUnit

@YawnProjection
internal data class CartItemPromoDetail(
    val cartItemToken: Token<CART_ITEM>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantity: Long?,
    val priceCents: Long?,
    val currency: CurrencyUnit?,
    val testerPriceCents: Long?,
    val testerPriceCurrency: CurrencyUnit?,
    val includesTester: Boolean?,
    val merchandisingType: Product.MerchandisingType? = null,
    val prepackToken: Token<PREPACK>? = null,
)

@YawnProjection
internal data class CartPromoPrepackItem(
    val prepackToken: Token<PREPACK>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantityPerPack: Long,
    val saleState: Product.State?,
)

internal object CartItemQueries {
    /**
     * Recency is the replicated `cart_items.createdAt`, so a product removed and re-added keeps its
     * original position — the source updates `addedToCartAt` for that transition, and that column is not
     * on [com.faire.carts.CartItemEvent]. The column is also second-granular, so items added within the
     * same second fall back to token order.
     */
    fun productTokensInCartMostRecentFirst(
        session: ReadSession,
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItem ->
            addEq(cartItem.cartToken, cartToken)
            addEq(cartItem.brandToken, brandToken)
            addOr(
                YawnRestrictions.isNull(cartItem.quantity),
                YawnRestrictions.gt(cartItem.quantity, 0L),
            )
            orderDesc(cartItem.createdAt)
            orderAsc(cartItem.productToken)
            project(cartItem.productToken)
        }.list().distinct()
    }

    fun quantityByProductOptionToken(
        session: ReadSession,
        cartToken: Token<CART>,
        productToken: Token<PRODUCT>,
    ): Map<Token<PRODUCT_OPTION>, Long> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItem ->
            addEq(cartItem.cartToken, cartToken)
            addEq(cartItem.productToken, productToken)
            addGt(cartItem.quantity, 0L)
            addOr(
                YawnRestrictions.isNull(cartItem.savedForLater),
                YawnRestrictions.eq(cartItem.savedForLater, false),
            )
            project(
                YawnProjections.pair(
                    YawnProjections.groupBy(cartItem.productOptionToken),
                    YawnProjections.sum(cartItem.quantity),
                ),
            )
        }.list().toMap().filterNotNullValues()
    }

    fun cartItemPromoDetailsForBrand(
        session: ReadSession,
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
    ): List<CartItemPromoDetail> {
        return session.createYawnProjectedCriteria(DbCartItemTable) { cartItem ->
            val product = join(cartItem.product, joinType = JoinType.LEFT_OUTER_JOIN)
            addEq(cartItem.cartToken, cartToken)
            addEq(cartItem.brandToken, brandToken)
            addOr(
                YawnRestrictions.isNull(cartItem.quantity),
                YawnRestrictions.gt(cartItem.quantity, 0L),
            )
            addOr(
                YawnRestrictions.isNull(cartItem.savedForLater),
                YawnRestrictions.eq(cartItem.savedForLater, false),
            )
            project(
                CartItemPromoDetailProjection.create(
                    cartItemToken = cartItem.token,
                    productToken = cartItem.productToken,
                    productOptionToken = cartItem.productOptionToken,
                    quantity = cartItem.quantity,
                    priceCents = cartItem.priceCents,
                    currency = cartItem.currency,
                    testerPriceCents = cartItem.testerPriceCents,
                    testerPriceCurrency = cartItem.testerPriceCurrency,
                    includesTester = cartItem.includesTester,
                    merchandisingType = product.merchandisingType,
                    prepackToken = cartItem.productCollectionToken,
                ),
            )
        }.list()
    }

    fun findPublishedItemsByPrepackTokens(
        session: ReadSession,
        prepackTokens: Set<Token<PREPACK>>,
    ): Map<Token<PREPACK>, List<CartPromoPrepackItem>> {
        return prepackTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbProductCollectionItemTable) { item ->
                val option = join(item.productOption, joinType = JoinType.LEFT_OUTER_JOIN)
                addIn(item.productCollectionToken, chunk)
                addEq(item.productCollectionState, ProductCollection.State.PUBLISHED)
                addOr(
                    YawnRestrictions.isNull(option.lifecycleState),
                    YawnRestrictions.ne(option.lifecycleState, Product.LifecycleState.SOFT_DELETED),
                )
                addGt(item.quantity, 0L)
                project(
                    CartPromoPrepackItemProjection.create(
                        prepackToken = item.productCollectionToken,
                        productToken = item.productToken,
                        productOptionToken = item.productOptionToken,
                        quantityPerPack = item.quantity,
                        saleState = option.state,
                    ),
                )
            }.list()
        }.groupBy { it.prepackToken }
    }
}
