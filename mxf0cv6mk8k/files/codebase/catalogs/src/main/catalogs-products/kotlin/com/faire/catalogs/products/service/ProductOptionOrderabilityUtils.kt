package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.core.protos.ShippingWindow
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductOption

/**
 * Helper functions for product option orderability
 */
internal object ProductOptionOrderabilityUtils {
    /**
     * When a product has options with mixed: [ProductOption.orderabilityType], [ProductOption.stopSellingAt],
     * ShipWindow([ProductOption.expectedShipDate] + [ProductOption.expectedShipWindowDays]) it indicates that
     * the brand is in the treatment group of PPOL. Once experiment rolls out to 100% remove this
     */
    fun isProductMixed(session: ReadSession, dbProduct: DbCatalogProduct): Boolean {
        val productOrderabilityCounts = dbProduct.orderability.productOrderabilityCounts ?: return false
        val mixedOrderability = productOrderabilityCounts.immediatelyOrderableOptionsCount != 0L
            && productOrderabilityCounts.preorderableOptionsCount != 0L
        if (mixedOrderability) return true

        if (productOrderabilityCounts.preorderableOptionsCount == 0L) return false

        val dbOptions = dbProduct.getNonDeletedOptions()
        val mixedShipWindows = dbOptions.distinctBy { option ->
            ShippingWindow.from(
                expectedShipDate = option.orderability.expectedShipDate?.millis ?: 0L,
                expectedShipWindowDays = option.orderability.expectedShipWindowDays?.toLong() ?: 0L,
            )
        }.size > 1
        if (mixedShipWindows) return true

        return dbOptions.distinctBy { it.stopSellingAt }.size > 1
    }
}
