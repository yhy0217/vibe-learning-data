package com.faire.catalogs.replication.events

import com.faire.brand.ShopPreferencesEvent
import com.faire.catalogs.images.UpdateProductImageTagsJob
import com.faire.catalogs.persistence.queries.ShopPreferencesQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogShopPreferences
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOP_SETTINGS)
internal class ShopPreferencesEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : ReplicatedEntityEventConsumer<DbCatalogShopPreferences, ShopPreferencesEvent>() {
    override fun getEntityOrNull(session: ReadSession, event: ShopPreferencesEvent): DbCatalogShopPreferences? {
        return ShopPreferencesQueries.getShopPreferencesOrNull(session, event.brandToken)
    }

    override fun syncDbEntities(
        session: WriteSession,
        dbEntity: DbCatalogShopPreferences,
        event: ShopPreferencesEvent,
        isUpdate: Boolean,
    ) {
        val oldProductImageTags = dbEntity.productImageTags

        super.syncDbEntities(session, dbEntity, event, isUpdate)

        if (dbEntity.productImageTags != oldProductImageTags) {
            jobPublisher.publish(
                UpdateProductImageTagsJob(
                    brandToken = event.brandToken,
                    addTag = dbEntity.productImageTags,
                    removeTag = oldProductImageTags,
                ),
            )
        }
    }
}
