package com.faire.catalogs.persistence.entities

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_EXPECTED_SHIP_DATE
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_EXPECTED_SHIP_WINDOW_DAYS
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_ORDERABILITY_TYPE
import com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_SOLD_IN_PREPACKS
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.ProductOption
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EnumType
import javax.persistence.Enumerated

@Embeddable
class DbCatalogProductOptionOrderabilityData {
    @Column(nullable = false)
    var soldInPrePacks: Boolean = DEFAULT_SOLD_IN_PREPACKS

    @Column
    @Enumerated(EnumType.STRING)
    var orderabilityType: ProductOption.OrderabilityType? = DEFAULT_ORDERABILITY_TYPE

    @Column
    var expectedShipDate: DateTime? = DEFAULT_EXPECTED_SHIP_DATE

    @Column
    var expectedShipWindowDays: Int? = DEFAULT_EXPECTED_SHIP_WINDOW_DAYS

    fun isPreorder(): Boolean {
        return orderabilityType == ProductOption.OrderabilityType.PREORDER
    }

    fun getExpectedShipWindow(): ShippingWindow? {
        return ShippingWindow.from(expectedShipDate, expectedShipWindowDays)
    }

    override fun hashCode(): Int {
        return Objects.hash(
            soldInPrePacks,
            orderabilityType,
            expectedShipDate,
            expectedShipWindowDays,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (other === this) return true

        if (other !is DbCatalogProductOptionOrderabilityData) return false

        return soldInPrePacks == other.soldInPrePacks &&
            orderabilityType == other.orderabilityType &&
            expectedShipDate == other.expectedShipDate &&
            expectedShipWindowDays == other.expectedShipWindowDays
    }

    fun sync(event: ProductOptionEvent) {
        soldInPrePacks = event.soldInPrePacks == true
        orderabilityType = event.orderabilityType
        expectedShipDate = event.expectedShipDate
        expectedShipWindowDays = event.expectedShipWindowDays
    }
}
