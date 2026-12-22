package com.faire.catalogs.inventory.service

import com.faire.api.ApiException
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.metrics.FaireLocationWriteBlockedMetric
import com.faire.catalogs.inventory.metrics.FaireLocationWriteBlockedMetric.Labels
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product

private val FAIRE_LOCATION_WRITER_SOURCES = setOf(
    Product.CreatedWith.FULFILLED_BY_FAIRE,
    Product.CreatedWith.ORDER_MANAGEMENT,
)

@TagProductArea(ProductArea.INVENTORY)
internal object FaireLocationWriteGuard {
    fun requireAllowed(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        managedBy: InventoryLocationManagedBy?,
        changeSource: ProductCreationSource?,
    ) {
        if (managedBy != InventoryLocationManagedBy.FAIRE) {
            return
        }
        val createdWith = changeSource?.createdWith
        if (createdWith in FAIRE_LOCATION_WRITER_SOURCES) {
            return
        }
        FaireLocationWriteBlockedMetric.increment(Labels.CREATED_WITH withValue createdWith)
        throw ApiException.forbidden(
            "Inventory location ${inventoryLocationToken.id} is managed by Faire and cannot be written " +
                "with change source ${createdWith ?: "none"}",
        )
    }
}
