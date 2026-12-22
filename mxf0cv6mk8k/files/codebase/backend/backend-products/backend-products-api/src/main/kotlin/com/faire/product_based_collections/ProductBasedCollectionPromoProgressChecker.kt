package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.proto.data.FaireMoney

/**
 * This interface exposes functions to fetch the progress for the current retailer in session towards the
 * provided ProductBasedCollectionPromo.
 */
interface ProductBasedCollectionPromoProgressChecker {
    /**
     * Returns the retailer-in-session's progress towards the given [promoToken], which must belong to the
     * collection identified by [productBasedCollectionToken]. Throws a 404 if the promo does not belong to
     * the collection or the collection is not retailer-visible.
     */
    fun getRetailerCollectionPromoProgress(
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        promoToken: Token<PRODUCT_BASED_COLLECTION_PROMO>,
    ): OrderAmountProgress

    /**
     * Progress towards a QualificationType.MINIMUM_AMOUNT ProductBasedCollectionPromo, returned in the retailer's
     * currency
     */
    data class OrderAmountProgress(
        val minimumOrderAmount: FaireMoney,
        val currentOrderAmount: FaireMoney,
    )
}
