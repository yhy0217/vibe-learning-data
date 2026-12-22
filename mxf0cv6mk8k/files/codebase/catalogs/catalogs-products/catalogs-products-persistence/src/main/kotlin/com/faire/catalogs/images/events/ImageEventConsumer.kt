package com.faire.catalogs.images.events

import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.service.ProjectedImageParentFinder
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.entity_version.child_entity.ParentEntityUpdater
import com.faire.entity_version.images.ImageParentBumpingDurationMetric
import com.faire.entity_version.images.ImageParentVersionBumpConfig
import com.faire.images.ImageEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)
class ImageEventConsumer @Inject internal constructor(
    private val imageParentVersionBumpConfig: ImageParentVersionBumpConfig,
    private val parentEntityUpdater: ParentEntityUpdater,
    private val projectedImageParentFinders: Set<ProjectedImageParentFinder>,
) : BatchReplicatedExposedEntityEventConsumer<DbCatalogImage, ImageEvent, IMAGE>() {
    /**
     * With CRDB, locking (setting a FOR UPDATE) with a nullable outer join is not supported.
     *
     * Images eagerly loads tags which does a LEFT OUTER JOIN since it's possible that a tag doesn't exist for an image.
     * This is not compatible with this locking mechanism.
     */
    override fun isCompatibleWithPessimisticWriteLock(session: ReadSession): Boolean {
        return !session.isCockroachDB()
    }

    /**
     * [DbCatalogImage] has no child entities, so a second update would only rerun image parent version bumping: another
     * flush and the same product and option lookups, keeping the transaction open longer after it reads product rows
     * and making serialization conflicts more likely.
     */
    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    /**
     * Leaves images the event didn't change out of [onCreatedOrUpdatedEntityBatch], so their parents aren't looked up
     * or bumped. Most events for images catalogs already has are repeat deliveries of a version it already applied.
     * Still applies those events, so a newer version with the same content advances the image's source version.
     */
    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbCatalogImage?,
        event: ImageEvent,
    ): DbCatalogImage? {
        val hasRelevantChanges = dbExistingEntity?.hasRelevantChanges(event) ?: true
        val dbImage = super.createOrUpdateExistingIfRelevant(session, dbExistingEntity, event) ?: return null
        return dbImage.takeIf { hasRelevantChanges }
    }

    /**
     * Defers the parent lookups that each image write would otherwise run, because [onCreatedOrUpdatedEntityBatch]
     * bumps the parents of the whole batch.
     */
    override fun doCreateOrUpdateEntity(
        session: WriteSession,
        dbExistingEntity: DbCatalogImage?,
        event: ImageEvent,
    ): DbCatalogImage {
        return imageParentVersionBumpConfig.deferImageParentLookupsToBatch {
            super.doCreateOrUpdateEntity(session, dbExistingEntity, event)
        }
    }

    /**
     * Bumps each product and option that uses a created or changed image once, so images that share a product cost no
     * more lookups than one image. Still skips the bumps when the caller has asked to skip parent lookups, as each write
     * would.
     */
    override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<DbCatalogImage>,
        events: Collection<ImageEvent>,
    ) {
        if (dbEntities.isEmpty() || imageParentVersionBumpConfig.shouldSkipParentLookupsForInBandOperation()) return
        bumpImageParents(session, dbEntities.mapToSet { it.token })
    }

    @Trace
    private fun bumpImageParents(session: WriteSession, imageTokens: Set<Token<IMAGE>>) {
        session.flush()
        ImageParentBumpingDurationMetric.trackExecutionTime(
            listOf(ImageParentBumpingDurationMetric.Labels.BATCHED withValue true),
        ) {
            val parentVersions = projectedImageParentFinders.flatMapTo(mutableSetOf()) { finder ->
                finder.findParentVersionsByImageTokens(session, imageTokens)
            }
            for (parentVersion in parentVersions) {
                parentEntityUpdater.bumpParentVersionForChildUpdateAsync(session, parentVersion)
            }
        }
    }
}
