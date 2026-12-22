package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.OrderItem
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

internal object OrderItemQueries : EntityQueries<DbOrderItem>(DbOrderItem::class.java) {

    /**
     * Mirrors the monolith's `OrderItemQueries.findRecentBrandOrderItemsForRetailerAndProduct`, joined
     * from [DbBrandOrder] since [DbOrderItem] only has the reverse `orderItems` collection.
     *
     * `productOptionToken`/`quantity` are filtered as part of both queries (not just after fetching) so an
     * order still missing either from the Layout backfill neither counts toward the cap nor surfaces a
     * row with a null value — the DB, not the caller, decides which orders are complete enough to return.
     */
    fun findRecentBrandOrderItemsForRetailerAndProduct(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        maxBrandOrders: Int,
    ): List<RetailerProductOrderItem> {
        // Two DB queries because a LIMIT on the joined item rows would cut off mid-order, so the brand
        // orders have to be picked first.
        val recentBrandOrderTokens = session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
            val items = join(brandOrder.orderItems)
            addEq(brandOrder.retailerToken, retailerToken)
            addNotEq(brandOrder.state, BrandOrder.State.CANCELED)
            addEq(items.productToken, productToken)
            addEq(items.type, OrderItem.Type.PRODUCT)
            addNotEq(items.state, OrderItem.State.CANCELED)
            addIsNotNull(items.productOptionToken)
            addIsNotNull(items.quantity)
            orderDesc(brandOrder.sourceCreatedAt)
            orderDesc(brandOrder.token)
            project(YawnProjections.pair(brandOrder.token, brandOrder.sourceCreatedAt))
        }.distinct().maxResults(maxBrandOrders).list().map { it.first }

        if (recentBrandOrderTokens.isEmpty()) return listOf()

        return session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
            val items = join(brandOrder.orderItems)
            addIn(brandOrder.token, recentBrandOrderTokens)
            addEq(items.productToken, productToken)
            addEq(items.type, OrderItem.Type.PRODUCT)
            addNotEq(items.state, OrderItem.State.CANCELED)
            addIsNotNull(items.productOptionToken)
            addIsNotNull(items.quantity)
            orderDesc(brandOrder.sourceCreatedAt)
            orderDesc(brandOrder.token)
            orderAsc(items.token)
            project(
                OrderItemQueries_RetailerProductOrderItemProjection.create(
                    brandOrderToken = brandOrder.token,
                    brandOrderCreatedAt = brandOrder.sourceCreatedAt,
                    productOptionToken = items.productOptionToken,
                    quantity = items.quantity,
                    productCollectionToken = items.productCollectionToken,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class RetailerProductOrderItem(
        val brandOrderToken: Token<BRAND_ORDER>,
        val brandOrderCreatedAt: DateTime,
        val productOptionToken: Token<PRODUCT_OPTION>?,
        val quantity: Long?,
        val productCollectionToken: Token<PREPACK>?,
    )
}
