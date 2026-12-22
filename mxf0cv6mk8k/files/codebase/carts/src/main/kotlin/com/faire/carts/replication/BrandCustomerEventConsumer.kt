package com.faire.carts.replication

import com.faire.brand.BrandCustomerEvent
import com.faire.carts.persistence.DbBrandCustomer
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.mapNotNullToSet
import com.faire.core.event.RawBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.direct.FaireDirectRelationshipFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandCustomerEventConsumer @Inject internal constructor(
    private val faireDirectRelationshipFetcher: FaireDirectRelationshipFetcher,
) : RawBatchReplicatedExposedEntityEventConsumer<DbBrandCustomer, BrandCustomerEvent, BRAND_CUSTOMER>() {

    override fun consumeBatch(events: List<BrandCustomerEvent>) {
        super.consumeBatch(events)

        for (retailerToken in events.mapNotNullToSet { it.retailerToken }) {
            faireDirectRelationshipFetcher.invalidateImplicitBrandRelationshipCacheForRetailer(retailerToken)
        }
    }
}
