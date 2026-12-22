package com.faire.catalogs.inventory.events

import com.faire.catalogs.inventory.jobs.SyncInventoryLocationsToDefaultShippingOriginJob
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsBrandShippingOrigin
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.shipments.BrandShippingOriginEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsBrandShippingOriginEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : BatchReplicatedExposedEntityEventConsumer<
    DbCatalogsBrandShippingOrigin,
    BrandShippingOriginEvent,
    BRAND_SHIPPING_ORIGIN,
    >() {

    override fun onCreatedOrUpdatedEntityBatch(
        _session: WriteSession,
        dbEntities: Collection<DbCatalogsBrandShippingOrigin>,
        _events: Collection<BrandShippingOriginEvent>,
    ) {
        val jobs = dbEntities
            .map { it.brandToken }
            .distinct()
            .map { brandToken -> SyncInventoryLocationsToDefaultShippingOriginJob(brandToken = brandToken) }
        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }
}
