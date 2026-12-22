package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncType
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class BrandProductImageSyncEventListener @Inject internal constructor(
    private val brandProductContentSyncService: BrandProductContentSyncService,
    private val jobPublisher: JobPublisher,
) : PosSyncEventListener {
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        val brandLinkData = brandProductContentSyncService.getBrandLinkDataForPosLink(posLinkToken)
            ?: return

        if (!brandProductContentSyncService.shouldTriggerContentSyncForProductUpdate(
                brandLinkId = brandLinkData.brandLinkId,
                posProductId = posProductId,
                posProductChangeSet = posProductChangeSet,
                contentSyncType = ContentSyncType.IMAGES,
            )
        ) {
            return
        }

        jobPublisher.publish(
            FaireProductImagesChangedJob(
                brandLinkToken = brandLinkData.brandLinkToken,
                posProductId = posProductId,
                changeSet = posProductChangeSet,
                pushAllImages = false,
            ),
        )
    }
}
