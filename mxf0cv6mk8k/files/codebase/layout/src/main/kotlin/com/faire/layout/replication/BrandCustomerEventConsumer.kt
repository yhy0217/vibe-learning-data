package com.faire.layout.replication

import com.faire.brand.BrandCustomerEvent
import com.faire.brand.BrandMinimums
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.mapNotNullToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandCustomer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Layout invalidates the same account cache when a retailer or linked owner user replicates late.
 * Unlinked uploads, users without the matching retailer token and previous retailers after brand customer reassignment
 * can rely on expiry alone: one day in Redis and up to another day in memory.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandCustomerEventConsumer @Inject constructor(
    private val brandMinimums: BrandMinimums,
) : BatchReplicatedExposedEntityEventConsumer<DbBrandCustomer, BrandCustomerEvent, BRAND_CUSTOMER>() {
    override fun afterCommit(winners: List<BrandCustomerEvent>) {
        brandMinimums.invalidateAccountBrandCustomersCache(winners.mapNotNullToSet { it.retailerToken })
    }
}
