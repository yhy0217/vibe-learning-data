package com.faire.catalogs.persistence.entities

import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_EXPECTED_SHIP_DATE
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_EXPECTED_SHIP_WINDOW_DAYS
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_IS_PREORDERABLE
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_MIN_ORDER_QUANTITY
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_PER_STYLE_MIN_ORDER_QUANTITY
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_UNIT_MULTIPLIER
import com.faire.common.addIfNotNull
import com.faire.core.protos.ShippingWindow
import com.faire.products.inventory.InventoryQuantity.Quantity
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany

@Embeddable
class DbCatalogProductOrderabilityData {
    @Column
    var unitMultiplier: Long = DEFAULT_UNIT_MULTIPLIER

    @Column(nullable = false)
    var minOrderQuantity: Quantity = DEFAULT_MIN_ORDER_QUANTITY

    @Column(nullable = false)
    var perStyleMinOrderQuantity: Quantity = DEFAULT_PER_STYLE_MIN_ORDER_QUANTITY

    @Column(nullable = false)
    var isPreorderable: Boolean = DEFAULT_IS_PREORDERABLE

    @Column
    var expectedShipDate: DateTime? = DEFAULT_EXPECTED_SHIP_DATE

    @Column
    var expectedShipWindowDays: Int? = DEFAULT_EXPECTED_SHIP_WINDOW_DAYS

    val minimumInStockLevel: Quantity
        get() = minOrderQuantity.coerceAtLeast(unitMultiplier)

    val isOpenSizing: Boolean
        get() = perStyleMinOrderQuantity.quantity > 0

    fun getExpectedShipWindow(): ShippingWindow? {
        return ShippingWindow.from(expectedShipDate, expectedShipWindowDays)
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    private val productOrderabilityCountsList: MutableList<DbCatalogProductOrderabilityCounts> = mutableListOf()

    val productOrderabilityCounts: DbCatalogProductOrderabilityCounts?
        get() = productOrderabilityCountsList.singleOrNull()

    fun setProductOrderabilityCounts(productOrderabilityCounts: DbCatalogProductOrderabilityCounts?) {
        productOrderabilityCountsList.clear()
        productOrderabilityCountsList.addIfNotNull(productOrderabilityCounts)
    }

    override fun hashCode(): Int {
        return Objects.hash(
            unitMultiplier,
            minOrderQuantity,
            perStyleMinOrderQuantity,
            isPreorderable,
            expectedShipDate,
            expectedShipWindowDays,
            productOrderabilityCounts,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (other === this) return true

        if (other !is DbCatalogProductOrderabilityData) return false

        return unitMultiplier == other.unitMultiplier &&
            minOrderQuantity == other.minOrderQuantity &&
            perStyleMinOrderQuantity == other.perStyleMinOrderQuantity &&
            isPreorderable == other.isPreorderable &&
            expectedShipDate == other.expectedShipDate &&
            expectedShipWindowDays == other.expectedShipWindowDays &&
            productOrderabilityCounts == other.productOrderabilityCounts
    }
}
