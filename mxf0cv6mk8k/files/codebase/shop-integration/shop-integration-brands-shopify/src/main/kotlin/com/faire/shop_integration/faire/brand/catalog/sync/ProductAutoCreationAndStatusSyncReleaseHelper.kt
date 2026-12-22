package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.LowRiskExistingIntegrationsMigrationFlow
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkReleaseStatuses
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBannerService
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper class to manage the release of the product auto creation and status sync features.
 *
 * Once a new brand link is created we record the feature's release status on the database so we can gradually roll out
 * the feature for new incoming brands.
 *
 * When verifying if the feature is released for a new brand link, we still check the new-integration setting value to
 * allow fast rollbacks. Existing brand links have no such switch: their stored release-status flags alone decide, so
 * clearing those flags is the way to stop the feature for one of them.
 *
 * TODO(FD-224994): Remove this class once the feature is fully released.
 */

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
internal class ProductAutoCreationAndStatusSyncReleaseHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val releaseStatusesFactory: DbBrandLinkReleaseStatuses.Factory,
    private val shopifySalesChannelBannerService: ShopifySalesChannelBannerService,
    private val clock: Clock,
) {
    fun recordReleaseStatusForNewBrandLink(session: WriteSession, dbBrandLink: DbBrandLink) {
        val isFeatureReleasedForBrand = settings.get(
            dbBrandLink.faire_brand.token,
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
        )

        if (!isFeatureReleasedForBrand) {
            return
        }

        if (dbBrandLink.releaseStatuses == null) {
            val dbBrandLinkReleaseStatuses = releaseStatusesFactory.create(
                session = session,
                brandLink = dbBrandLink,
                productAutoCreationAndStatusSyncReleased = true,
            )
            dbBrandLink.releaseStatuses = dbBrandLinkReleaseStatuses
        } else {
            dbBrandLink.releaseStatuses!!.releaseProductAutoCreationAndStatusSync()
        }
    }

    /**
     * Marks an existing brand link as released once it finishes the update flow. Every existing link may take that
     * flow, so finishing it is the only thing that releases the link.
     */
    fun recordReleaseStatusForExistingBrandLink(session: WriteSession, dbBrandLink: DbBrandLink) {
        if (dbBrandLink.releaseStatuses == null) {
            val dbBrandLinkReleaseStatuses = releaseStatusesFactory.create(
                session = session,
                brandLink = dbBrandLink,
                productAutoCreationAndStatusSyncReleasedForExistingIntegration = true,
            )
            dbBrandLink.releaseStatuses = dbBrandLinkReleaseStatuses
        } else {
            dbBrandLink.releaseStatuses!!.releaseProductAutoCreationAndStatusSyncForExistingIntegration()
        }

        dismissUpdateBanner(session, dbBrandLink)
    }

    @Trace
    fun isReleasedForBrand(brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: return@callReplicaReadOnly false
            isReleasedForBrandLink(session, dbBrandLink)
        }
    }

    @Trace
    fun isReleasedForBrandLink(session: ReadSession, dbBrandLink: DbBrandLink): Boolean {
        return ProductAutoCreationAndStatusSyncReleaseStatusResolver.isReleased(toReleaseFlags(session, dbBrandLink))
    }

    @Trace
    fun isReleasedForPosLink(posLinkToken: Token<RETAILER_POS_LINK>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                ?: return@callPrimaryReadOnly false
            isReleasedForBrandLink(session, dbBrandLink)
        }
    }

    fun getReleaseStatusInfo(brandToken: Token<BRAND>): ReleaseStatusInfo {
        val releaseStatusInfo = transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: return@callReplicaReadOnly ReleaseStatusInfo(
                    isReleased = false,
                    requiresPostForceMigrationTasks = false,
                    bucket = ReleaseStatusBucket.NOT_BUCKETED,
                )
            ReleaseStatusInfo(
                isReleased = isReleasedForBrandLink(session, dbBrandLink),
                requiresPostForceMigrationTasks = dbBrandLink.releaseStatuses?.requiresPostForceMigrationTasks == true,
                bucket = getBucketForBrandLink(session, dbBrandLink),
            )
        }
        if (!releaseStatusInfo.isReleased) {
            logger.warn("Unexpected: Brand $brandToken is not released")
        }
        return releaseStatusInfo
    }

    fun getBucketForBrand(brandToken: Token<BRAND>): ReleaseStatusBucket {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: return@callReplicaReadOnly ReleaseStatusBucket.NOT_BUCKETED

            getBucketForBrandLink(session, dbBrandLink)
        }
    }

    fun getBucketForBrandLink(session: ReadSession, dbBrandLink: DbBrandLink): ReleaseStatusBucket {
        return ProductAutoCreationAndStatusSyncReleaseStatusResolver.resolveBucket(toReleaseFlags(session, dbBrandLink))
    }

    fun getLowRiskExistingIntegrationMigrationFlow(
        releaseStatusBucket: ReleaseStatusBucket,
    ): LowRiskExistingIntegrationsMigrationFlow? {
        return ProductAutoCreationAndStatusSyncReleaseStatusResolver.lowRiskExistingIntegrationMigrationFlow(
            releaseStatusBucket,
        )
    }

    private fun toReleaseFlags(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
    ): ProductAutoCreationAndStatusSyncReleaseStatusResolver.ReleaseFlags {
        val brandToken = dbBrandLink.faire_brand.token
        val releaseStatuses = dbBrandLink.releaseStatuses
        return ProductAutoCreationAndStatusSyncReleaseStatusResolver.ReleaseFlags(
            newIntegrationReleased = releaseStatuses?.productAutoCreationAndStatusSyncReleased == true,
            newIntegrationSettingEnabled = settings.get(
                brandToken,
                ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            ),
            existingIntegrationReleased = releaseStatuses?.productAutoCreationAndStatusSyncReleasedForExistingIntegration == true,
            legacyLowRiskIntegrationReleased =
            releaseStatuses?.productAutoCreationAndStatusSyncReleasedForLegacyLowRiskIntegration == true,
            legacyHighRiskIntegrationReleased =
            releaseStatuses?.productAutoCreationAndStatusSyncReleasedForLegacyHighRiskIntegration == true,
        )
    }

    private fun dismissUpdateBanner(session: WriteSession, dbBrandLink: DbBrandLink) {
        shopifySalesChannelBannerService.dismissBannerInSession(
            session = session,
            dismissedAt = clock.currentInstant(),
            bannerType = ShopifySalesChannelBannerType.UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC,
            dbBrandLink = dbBrandLink,
        )
    }

    data class ReleaseStatusInfo(
        val isReleased: Boolean,
        val requiresPostForceMigrationTasks: Boolean,
        val bucket: ReleaseStatusBucket,
    )
}
