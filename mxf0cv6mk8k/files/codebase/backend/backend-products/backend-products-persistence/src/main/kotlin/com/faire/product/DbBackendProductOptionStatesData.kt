// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductStatesMixin
import com.faire.orders.DbOrderProductOptionStates
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EnumType
import javax.persistence.Enumerated

@Embeddable
class DbBackendProductOptionStatesData : ProductStatesMixin, DbOrderProductOptionStates {

    @Column(name = "state", nullable = false)
    @Enumerated(EnumType.STRING)
    override var state: State = DEFAULT_STATE
        private set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override var lifecycleState: LifecycleState = DEFAULT_LIFECYCLE_STATE
        private set

    @Column
    override var backorderedUntilDate: DateTime? = null
        private set

    fun sync(event: ProductOptionEvent) {
        lifecycleState = event.lifecycleState
        state = event.state
        backorderedUntilDate = event.extraDataForCatalogSync?.backorderedUntilDate
    }

    override fun hashCode(): Int = Objects.hash(state, lifecycleState, backorderedUntilDate)

    override fun equals(other: Any?): Boolean {
        if (other === this) return true
        if (other !is DbBackendProductOptionStatesData) return false
        return state == other.state &&
            lifecycleState == other.lifecycleState &&
            backorderedUntilDate == other.backorderedUntilDate
    }
}

private val DEFAULT_STATE = State.NOT_FOR_SALE
private val DEFAULT_LIFECYCLE_STATE = LifecycleState.UNPUBLISHED
