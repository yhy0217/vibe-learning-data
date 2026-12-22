package com.faire.shop_integration.faire.brand.order_match

import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.castAs
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_order_fulfillment_sync_status")
internal class DbBrandOrderFulfillmentSyncStatus : DbTimestampedEntity() {
    @javax.persistence.Id
    @Column(name = "brand_order_match_id")
    override lateinit var id: Id<DbBrandOrderFulfillmentSyncStatus>

    @Column
    @Version
    var version: Long = 0

    @Column(name = "fulfillment_sync_status", nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentSyncStatus: FulfillmentSyncStatus

    @Column(name = "fulfillment_sync_skip_reason")
    @Enumerated(EnumType.STRING)
    var fulfillmentSyncSkipReason: ShopifyFulfillmentSyncSkipReason? = null

    enum class FulfillmentSyncStatus {
        SUCCEEDED,
        SKIPPED,
        ERRORED,
        MANUAL_RESOLVED,
    }

    companion object {
        fun create(
            brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
            fulfillmentSyncStatus: FulfillmentSyncStatus,
            fulfillmentSyncSkipReason: ShopifyFulfillmentSyncSkipReason?,
        ): DbBrandOrderFulfillmentSyncStatus {
            return DbBrandOrderFulfillmentSyncStatus().apply {
                id = brandOrderMatchId.castAs()
                this.fulfillmentSyncStatus = fulfillmentSyncStatus
                this.fulfillmentSyncSkipReason = fulfillmentSyncSkipReason
            }
        }
    }
}
