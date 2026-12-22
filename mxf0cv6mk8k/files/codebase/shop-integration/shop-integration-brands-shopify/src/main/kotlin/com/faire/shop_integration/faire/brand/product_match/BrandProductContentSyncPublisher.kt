package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductContentChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.isImageContentSyncEnabled
import com.faire.shop_integration.faire.brand.sync.content_sync.isTextContentSyncEnabled
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Publishes one push-all content job and one push-all images job per POS product when a product becomes matched,
 * honouring the content sync settings of the brand link.
 */
@Singleton
internal class BrandProductContentSyncPublisher @Inject constructor(
    private val jobPublisher: JobPublisher,
) {
    fun publishPushAllContentJobs(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        posProductIds: Set<Id<DbPosProduct>>,
    ) {
        val textSyncEnabled = dbBrandLink.isTextContentSyncEnabled()
        val imageSyncEnabled = dbBrandLink.isImageContentSyncEnabled()
        if (!textSyncEnabled && !imageSyncEnabled) return

        val contentSyncJobs = if (textSyncEnabled) {
            posProductIds.map { posProductId ->
                FaireProductContentChangedJob(
                    brandLinkToken = dbBrandLink.token,
                    posProductId = posProductId,
                    pushAllContent = true,
                )
            }
        } else {
            listOf()
        }
        val imageSyncJobs = if (imageSyncEnabled) {
            posProductIds.map { posProductId ->
                FaireProductImagesChangedJob(
                    brandLinkToken = dbBrandLink.token,
                    posProductId = posProductId,
                    pushAllImages = true,
                )
            }
        } else {
            listOf()
        }
        jobPublisher.publishInBatch(contentSyncJobs + imageSyncJobs)
    }
}
