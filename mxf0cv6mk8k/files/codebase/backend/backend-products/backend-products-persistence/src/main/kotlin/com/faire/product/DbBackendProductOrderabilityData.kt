// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_EXPECTED_SHIP_DATE
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_EXPECTED_SHIP_WINDOW_DAYS
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_IS_PREORDERABLE
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_MIN_ORDER_QUANTITY
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_PER_STYLE_MIN_ORDER_QUANTITY
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_UNIT_MULTIPLIER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.orders.DbOrderProductOrderability
import com.faire.products.inventory.InventoryQuantity.Quantity
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@Embeddable
class DbBackendProductOrderabilityData : DbOrderProductOrderability {
    @Column
    override var unitMultiplier: Long = DEFAULT_UNIT_MULTIPLIER

    @Column(nullable = false)
    override var minOrderQuantity: Quantity = DEFAULT_MIN_ORDER_QUANTITY

    @Column(nullable = false)
    override var perStyleMinOrderQuantity: Quantity = DEFAULT_PER_STYLE_MIN_ORDER_QUANTITY

    @Column(name = "preorderable", nullable = false)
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

    fun isExpired(expirationTimeToCompare: DateTime): Boolean {
        if (!isPreorderable) {
            return false
        }

        val shipWindow = this.getExpectedShipWindow() ?: return false
        return shipWindow.end.isBefore(expirationTimeToCompare)
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    private val productOrderabilityCountsList: MutableList<DbBackendProductOrderabilityCounts> = mutableListOf()

    val productOrderabilityCounts: DbBackendProductOrderabilityCounts?
        get() = productOrderabilityCountsList.singleOrNull()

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

        if (other !is DbBackendProductOrderabilityData) return false

        return unitMultiplier == other.unitMultiplier &&
            minOrderQuantity == other.minOrderQuantity &&
            perStyleMinOrderQuantity == other.perStyleMinOrderQuantity &&
            isPreorderable == other.isPreorderable &&
            expectedShipDate == other.expectedShipDate &&
            expectedShipWindowDays == other.expectedShipWindowDays &&
            productOrderabilityCounts == other.productOrderabilityCounts
    }
}
