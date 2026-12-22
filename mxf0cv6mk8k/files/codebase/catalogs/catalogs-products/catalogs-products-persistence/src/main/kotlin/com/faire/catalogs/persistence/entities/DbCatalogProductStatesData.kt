package com.faire.catalogs.persistence.entities

import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.catalogs.products.ProductStatesMixin
import com.faire.catalogs.products.entities.EntityUpdateStatus
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.core.time.Clock
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EnumType
import javax.persistence.Enumerated

private val DEFAULT_STATE = State.NOT_FOR_SALE
private val DEFAULT_LIFECYCLE_STATE = LifecycleState.DRAFT

@Embeddable
class DbCatalogProductStatesData : ProductStatesMixin {

    @Column(name = "state", nullable = false)
    @Enumerated(EnumType.STRING)
    override var state: Product.State = DEFAULT_STATE
        private set

    @ProductChangeHistoryLoggedEntity.Field(LIFECYCLE_STATE)
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override var lifecycleState: Product.LifecycleState = DEFAULT_LIFECYCLE_STATE
        private set(value) {
            val nextStates = NextStates.computeNextStates(value)

            field = nextStates.lifecycleState
            val nextSaleState = nextStates.saleState
            if (nextSaleState != null) {
                state = nextSaleState
            }

            when (val update = nextStates.backorderedUntilDateUpdate) {
                is NextStates.BackorderedUntilDateUpdate.NoAction -> {
                    // do nothing
                }
                is NextStates.BackorderedUntilDateUpdate.SetValue -> {
                    backorderedUntilDate = update.backorderedUntilDate
                }
                is NextStates.BackorderedUntilDateUpdate.Clear -> {
                    backorderedUntilDate = null
                }
            }
        }

    @Column
    var backorderedUntilDate: DateTime? = null
        private set

    fun notForSale(): ProductUpdateStatus {
        require(state != State.DELETED) { "cannot undelete products!" }
        return changeSaleState(State.NOT_FOR_SALE)
    }

    fun publishWithSalesPaused(): ProductUpdateStatus = EntityUpdateStatus.merge(
        changeSaleState(State.SALES_PAUSED),
        changeLifecycleState(LifecycleState.PUBLISHED),
    )

    fun setPublishedAndSalesPaused(clock: Clock, backorderedDate: DateTime?): ProductUpdateStatus {
        var nextBackorderedUntilDate = backorderedUntilDate
        if (backorderedDate != null) {
            nextBackorderedUntilDate = backorderedDate
        }
        // clear any past dates
        if (nextBackorderedUntilDate != null && clock.currentDateTime().isAfter(nextBackorderedUntilDate)) {
            nextBackorderedUntilDate = null
        }

        return EntityUpdateStatus.merge(
            changeBackorderedUntilDate(nextBackorderedUntilDate),
            changeSaleState(State.SALES_PAUSED),
            changeLifecycleState(LifecycleState.PUBLISHED),
        )
    }

    fun publish(): ProductUpdateStatus = changeLifecycleState(LifecycleState.PUBLISHED)

    fun publishAndForSale(): ProductUpdateStatus = EntityUpdateStatus.merge(
        changeBackorderedUntilDate(nextBackorderedUntilDate = null),
        changeSaleState(State.FOR_SALE),
        changeLifecycleState(LifecycleState.PUBLISHED),
    )

    fun makeDraft(): ProductUpdateStatus = changeLifecycleState(LifecycleState.DRAFT)

    fun unPublish(): ProductUpdateStatus = changeLifecycleState(LifecycleState.UNPUBLISHED)

    fun delete(): ProductUpdateStatus = changeLifecycleState(LifecycleState.SOFT_DELETED)

    fun reAssignLifecycleState() {
        require(lifecycleState != LifecycleState.PUBLISHED) {
            "cannot reassign PUBLISHED as this requires re-computing sale states"
        }
        lifecycleState = lifecycleState
    }

    private fun changeSaleState(nextSaleState: State): ProductUpdateStatus {
        val currentSaleState = state
        state = nextSaleState
        return ProductUpdateStatus.from(hasProductUpdates = currentSaleState != state)
    }

    private fun changeLifecycleState(nextLifecycleState: LifecycleState): ProductUpdateStatus {
        val currentLifecycleState = lifecycleState
        lifecycleState = nextLifecycleState
        return ProductUpdateStatus.from(hasProductUpdates = nextLifecycleState != currentLifecycleState)
    }

    private fun changeBackorderedUntilDate(nextBackorderedUntilDate: DateTime?): ProductUpdateStatus {
        val currentBackorderedUntilDate = backorderedUntilDate
        backorderedUntilDate = nextBackorderedUntilDate
        return ProductUpdateStatus.from(hasProductUpdates = currentBackorderedUntilDate != nextBackorderedUntilDate)
    }

    override fun hashCode(): Int = Objects.hash(state, lifecycleState, backorderedUntilDate)

    override fun equals(other: Any?): Boolean {
        if (other === this) return true
        if (other !is DbCatalogProductStatesData) return false
        return state == other.state &&
            lifecycleState == other.lifecycleState &&
            backorderedUntilDate == other.backorderedUntilDate
    }
}
