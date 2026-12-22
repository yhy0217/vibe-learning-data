@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOrderabilityCounts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductOrderabilityCountsCalculator @Inject constructor() {

    /**
     * Call this after all changes to the product and option states have been done
     * DbProduct.options should be lazy loaded at this point
     */
    fun createOrUpdateOrderabilityCounts(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): DbCatalogProductOrderabilityCounts {
        val countsMap = dbProduct.optionsIncludingDeleted
            .filter { !it.states.isDeleted && it.states.isForSale && it.orderability.orderabilityType != null }
            .groupingBy { it.orderability.orderabilityType!! }
            .eachCount()

        val preorderableOptionsCount = countsMap.getOrElse(PREORDER) { 0 }.toLong()
        val immediatelyOrderableOptionsCount = countsMap.getOrElse(IMMEDIATE) { 0 }.toLong()

        return if (dbProduct.orderability.productOrderabilityCounts == null) {
            val productOrderabilityCounts = DbCatalogProductOrderabilityCounts.create(
                session = session,
                brandToken = dbProduct.brandToken,
                productToken = dbProduct.token,
                preorderableOptionsCount = preorderableOptionsCount,
                immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
            )
            dbProduct.orderability.setProductOrderabilityCounts(productOrderabilityCounts)
            productOrderabilityCounts
        } else {
            val dbProductOrderabilityCounts = dbProduct.orderability.productOrderabilityCounts!!
            if (dbProductOrderabilityCounts.immediatelyOrderableOptionsCount == immediatelyOrderableOptionsCount &&
                dbProductOrderabilityCounts.preorderableOptionsCount == preorderableOptionsCount
            ) {
                return dbProductOrderabilityCounts
            }
            dbProductOrderabilityCounts.preorderableOptionsCount = preorderableOptionsCount
            dbProductOrderabilityCounts.immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount
            session.update(dbProductOrderabilityCounts)
        }
    }
}
