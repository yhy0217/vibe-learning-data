package com.faire.catalogs.persistence.events

import com.faire.catalogs.brand.service.CatalogsBrandMilestones
import com.faire.catalogs.persistence.queries.BrandMilestoneQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandMilestone
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.users.BrandMilestoneEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.MILESTONES)
@Singleton
internal class BrandMilestoneEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogBrandMilestone, BrandMilestoneEvent>() {

    override fun shouldConsume(event: BrandMilestoneEvent): Boolean {
        return event.brandMilestone in CatalogsBrandMilestones.ALLOWED_MILESTONES
    }

    override fun getEntityOrNull(
        session: ReadSession,
        event: BrandMilestoneEvent,
    ): DbCatalogBrandMilestone? {
        return BrandMilestoneQueries.getOrNull(
            session = session,
            brandToken = event.brandToken,
            brandMilestone = event.brandMilestone,
        )
    }
}
