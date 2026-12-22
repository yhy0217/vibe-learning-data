// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductEvent
import com.faire.orders.DbOrderProductBrandAvailability
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EnumType
import javax.persistence.Enumerated

/**
 * Defines data around how a Brand decides to mark a product as available for sale.
 */
@Embeddable
class DbBackendProductBrandAvailabilityData : DbOrderProductBrandAvailability {
    /**
     * Whether this product can be sold when it would be out of stock.
     */
    @Column(nullable = false)
    override var allowSalesWhenOutOfStock: Boolean = DEFAULT_ALLOW_SALES_WHEN_OUT_OF_STOCK

    /**
     * The latest date this product can be purchased
     */
    @Column
    var orderByDate: DateTime? = DEFAULT_ORDER_BY_DATE

    /**
     * Keep products active past their orderByDate.
     * Products are traditionally auto deactivated at order date (or start ship date as fallback). Setting this flag to
     * true avoids this auto deactivation and requires brand to explicitly deactivate the product.
     * When a product reaches the order by date and this flag is true, the order remains active and it can still be
     * ordered: preordered before start ship date, and "immediately" ordered after the start ship date.
     */
    @Column
    var keepActivePastOrderByDate: Boolean? = DEFAULT_KEEP_ACTIVE_PAST_ORDER_BY_DATE

    @Column(name = "brand_availability", nullable = false)
    @Enumerated(EnumType.STRING)
    var availability: Product.BrandAvailability = DEFAULT_AVAILABILITY

    fun sync(event: ProductEvent) {
        allowSalesWhenOutOfStock = event.allowSalesWhenOutOfStock
        orderByDate = event.extraDataForCatalogSync!!.orderByDate
        keepActivePastOrderByDate = event.extraDataForCatalogSync!!.keepActivePastOrderByDate
        availability = event.extraDataForCatalogSync!!.brandAvailability ?: DEFAULT_AVAILABILITY
    }

    override fun hashCode(): Int {
        return Objects.hash(
            allowSalesWhenOutOfStock,
            availability,
            orderByDate,
            keepActivePastOrderByDate,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (other === this) return true

        if (other !is DbBackendProductBrandAvailabilityData) return false

        return allowSalesWhenOutOfStock == other.allowSalesWhenOutOfStock &&
            availability == other.availability &&
            orderByDate == other.orderByDate &&
            keepActivePastOrderByDate == other.keepActivePastOrderByDate
    }
}

private const val DEFAULT_ALLOW_SALES_WHEN_OUT_OF_STOCK = false
private const val DEFAULT_KEEP_ACTIVE_PAST_ORDER_BY_DATE = false
private val DEFAULT_AVAILABILITY = BrandAvailability.IN_STOCK
private val DEFAULT_ORDER_BY_DATE: DateTime? = null
