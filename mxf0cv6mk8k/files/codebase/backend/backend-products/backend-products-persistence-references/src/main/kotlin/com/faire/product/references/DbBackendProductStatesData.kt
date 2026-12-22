// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.references

import com.faire.catalogs.products.ProductStatesMixin
import com.faire.orders.DbOrderProductStates
import com.faire.proto.data.Product
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EnumType
import javax.persistence.Enumerated

@Embeddable
class DbBackendProductStatesData : ProductStatesMixin, DbOrderProductStates {

    @Column(name = "state", nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var state: Product.State
        internal set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var lifecycleState: Product.LifecycleState
        internal set

    @Column
    var backorderedUntilDate: DateTime? = null
        internal set

    override fun hashCode(): Int = Objects.hash(state, lifecycleState, backorderedUntilDate)

    override fun equals(other: Any?): Boolean {
        if (other === this) return true
        if (other !is DbBackendProductStatesData) return false
        return state == other.state &&
            lifecycleState == other.lifecycleState &&
            backorderedUntilDate == other.backorderedUntilDate
    }

    companion object {
        fun from(
            state: Product.State,
            lifecycleState: Product.LifecycleState,
            backorderedUntilDate: DateTime?,
        ): DbBackendProductStatesData {
            return DbBackendProductStatesData().apply {
                this.state = state
                this.lifecycleState = lifecycleState
                this.backorderedUntilDate = backorderedUntilDate
            }
        }
    }
}
