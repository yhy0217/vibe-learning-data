package com.faire.catalogs.persistence.entities

import com.faire.catalogs.inventory.api.InventoryProductOptionStates
import com.faire.catalogs.persistence.entities.NextStates
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductStatesMixin
import com.faire.catalogs.products.entities.EntityUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.core.time.Clock
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductFieldChange.FieldType.BACKORDERED_UNTIL_DATE
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import org.joda.time.DateTime
import java.util.Objects
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EnumType
import javax.persistence.Enumerated

private val DEFAULT_STATE = State.NOT_FOR_SALE
private val DEFAULT_LIFECYCLE_STATE = LifecycleState.UNPUBLISHED

@Embeddable
class DbCatalogProductOptionStatesData : ProductStatesMixin, InventoryProductOptionStates {

    @Column(name = "state", nullable = false)
    @Enumerated(EnumType.STRING)
    override var state: Product.State = DEFAULT_STATE

    @ProductChangeHistoryLoggedEntity.Field(OPTION_LIFECYCLE_STATE)
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override var lifecycleState: Product.LifecycleState = DEFAULT_LIFECYCLE_STATE
        set(value) {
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

    @ProductChangeHistoryLoggedEntity.Field(BACKORDERED_UNTIL_DATE)
    @Column
    override var backorderedUntilDate: DateTime? = null

    fun sync(event: ProductOptionEvent) {
        lifecycleState = event.lifecycleState

        state = event.state
        backorderedUntilDate = event.extraDataForCatalogSync?.backorderedUntilDate
    }

    fun notForSale(): ProductOptionUpdateStatus {
        require(state != State.DELETED) { "cannot undelete products!" }
        return changeSaleState(State.NOT_FOR_SALE)
    }

    fun publishWithSalesPaused(): ProductOptionUpdateStatus = EntityUpdateStatus.merge(
        changeSaleState(State.SALES_PAUSED),
        changeLifecycleState(LifecycleState.PUBLISHED),
    )

    fun setSalesPaused(clock: Clock, backorderedDate: DateTime?): ProductOptionUpdateStatus {
        // case 1. backorderedDate == null: intentionally clear the date
        // case 2. backorderedDate not null but in the past: clear because it's outdated
        // case 3. backorderedDate not null and in the future: only then set it to what's in the param
        val nextBackorderedUntilDate = if (backorderedDate != null && clock.currentDateTime().isAfter(backorderedDate)) {
            null
        } else {
            backorderedDate
        }

        return EntityUpdateStatus.merge(
            changeBackorderedUntilDate(nextBackorderedUntilDate),
            changeSaleState(State.SALES_PAUSED),
            changeLifecycleState(LifecycleState.PUBLISHED),
        )
    }

    fun publish(): ProductOptionUpdateStatus = changeLifecycleState(LifecycleState.PUBLISHED)

    fun setForSale(): ProductOptionUpdateStatus = EntityUpdateStatus.merge(
        changeBackorderedUntilDate(nextBackorderedUntilDate = null),
        changeSaleState(State.FOR_SALE),
        changeLifecycleState(LifecycleState.PUBLISHED),
    )

    fun makeDraft(): ProductOptionUpdateStatus = changeLifecycleState(LifecycleState.DRAFT)

    fun unPublish(): ProductOptionUpdateStatus = changeLifecycleState(LifecycleState.UNPUBLISHED)

    fun delete(): ProductOptionUpdateStatus = changeLifecycleState(LifecycleState.SOFT_DELETED)

    private fun changeSaleState(nextSaleState: State): ProductOptionUpdateStatus {
        val currentSaleState = state
        state = nextSaleState
        return ProductOptionUpdateStatus.from(currentSaleState != state)
    }

    private fun changeLifecycleState(nextLifecycleState: LifecycleState): ProductOptionUpdateStatus {
        val currentLifecycleState = lifecycleState
        lifecycleState = nextLifecycleState
        return ProductOptionUpdateStatus.from(nextLifecycleState != currentLifecycleState)
    }

    private fun changeBackorderedUntilDate(nextBackorderedUntilDate: DateTime?): ProductOptionUpdateStatus {
        val currentBackorderedUntilDate = backorderedUntilDate
        backorderedUntilDate = nextBackorderedUntilDate
        return ProductOptionUpdateStatus.from(currentBackorderedUntilDate != nextBackorderedUntilDate)
    }

    override fun hashCode(): Int = Objects.hash(state, lifecycleState, backorderedUntilDate)

    override fun equals(other: Any?): Boolean {
        if (other === this) return true
        if (other !is DbCatalogProductOptionStatesData) return false
        return state == other.state &&
            lifecycleState == other.lifecycleState &&
            backorderedUntilDate == other.backorderedUntilDate
    }
}
