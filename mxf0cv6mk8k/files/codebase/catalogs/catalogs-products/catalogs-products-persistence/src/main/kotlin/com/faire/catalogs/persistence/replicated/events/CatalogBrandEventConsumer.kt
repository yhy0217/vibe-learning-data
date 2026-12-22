package com.faire.catalogs.persistence.replicated.events

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.fulfillment.jobs.ResetFbfOffboardedBrandOptionsJob
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class CatalogBrandEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val inventoryLocationService: InventoryLocationService,
) : ExposedReplicatedEntityEventConsumer<DbCatalogBrand, BrandEvent>() {

    override fun syncDbEntities(session: WriteSession, dbEntity: DbCatalogBrand, event: BrandEvent, isUpdate: Boolean) {
        // For updates, [dbEntity] still holds the previously persisted state until super syncs the event onto it.
        val wasFbfEnrolledOrPreEnrolled = isUpdate && dbEntity.isFbfEnrolledOrPreEnrolled

        super.syncDbEntities(session, dbEntity, event, isUpdate)

        if (!isUpdate) {
            inventoryLocationService.findOrCreate(session, event.token)
        }

        if (wasFbfEnrolledOrPreEnrolled && !dbEntity.isFbfEnrolledOrPreEnrolled) {
            jobPublisher.publish(ResetFbfOffboardedBrandOptionsJob(brandToken = event.token))
        }
    }
}
