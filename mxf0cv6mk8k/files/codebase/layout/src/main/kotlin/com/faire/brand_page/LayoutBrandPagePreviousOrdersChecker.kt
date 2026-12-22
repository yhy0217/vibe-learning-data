package com.faire.brand_page

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.seams.BrandPagePreviousOrdersChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Whether the retailer has a qualifying order with the brand: a `retailer_purchased_products` row with
 * `purchaseState == ORDERED` (an order item that is neither canceled nor pending, see
 * [RetailerPurchasedProductPurchaseState.fromOrderItemState]) for a product that is PUBLISHED and FOR_SALE. An item
 * that has shipped but not been delivered still counts, so this does not use `lastDeliveredAt`.
 *
 * An unknown brand token throws badRequest. A retailer with no purchase rows, including one that is not replicated
 * yet, answers `false`.
 *
 * Purchases of a product option that was later soft-deleted still count: the rows are keyed by (retailer, product)
 * and carry no product-option reference to filter on. A product stays ORDERED once any of its order items was
 * ordered, so cancelling that item later does not turn the answer back to `false`.
 */
@Singleton
internal class LayoutBrandPagePreviousOrdersChecker @Inject constructor(
    private val transactor: Transactor,
) : BrandPagePreviousOrdersChecker {
    override fun hasPreviousOrders(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.findByTokenOrNull(session, brandToken) ?: throw badRequest("Invalid brand token")

            session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                val products = join(row.product)

                addEq(row.cid.retailerToken, retailerToken)
                addEq(row.brandToken, brandToken)
                addEq(row.purchaseState, RetailerPurchasedProductPurchaseState.ORDERED)
                addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
                addEq(products.state, Product.State.FOR_SALE)
            }.exists()
        }
    }
}
