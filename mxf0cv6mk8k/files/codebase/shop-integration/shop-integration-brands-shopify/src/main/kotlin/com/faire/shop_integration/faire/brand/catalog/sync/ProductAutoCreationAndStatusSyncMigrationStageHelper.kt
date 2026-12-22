package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_PRODUCT_AUTO_SYNC_EXISTING_LOW_RISK_INTEGRATIONS_V2_UNLINK_PRODUCTS_DELAY
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.IMPORT_PREFERENCE_SETUP_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.MIGRATION_NOT_STARTED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.PUBLISHING_REVIEW_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.REAUTHORIZATION_FINISHED
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBannerService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val VALID_MIGRATION_STAGE_TO_STORE = setOf(
    INTRO_FINISHED,
    REAUTHORIZATION_FINISHED,
    PUBLISHING_REVIEW_FINISHED,
    IMPORT_PREFERENCE_SETUP_FINISHED,
)

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

private val RELEASE_STAGES = setOf(
    IMPORT_PREFERENCE_SETUP_FINISHED,
    PUBLISHING_REVIEW_FINISHED,
)

@Singleton
internal class ProductAutoCreationAndStatusSyncMigrationStageHelper @Inject internal constructor(
    private val clock: Clock,
    private val dbMigrationStageFactory: DbProductAutoCreationAndStatusSyncMigrations.Factory,
    private val transactor: Transactor,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val jobPublisher: JobPublisher,
    private val shopifySalesChannelBannerService: ShopifySalesChannelBannerService,
    private val settings: Settings,
) {
    fun getLastCompletedMigrationStage(
        brandLinkId: Id<DbBrandLink>,
    ): ProductAutoCreationAndStatusSyncMigrationStage {
        return transactor.callPrimaryReadOnly { session ->
            ProductAutoCreationAndStatusSyncMigrationStageQueries.findByBrandLinkToken(
                session = session,
                brandLinkId = brandLinkId,
            )?.getLastCompletedMigrationStage() ?: MIGRATION_NOT_STARTED
        }
    }

    fun setCompletionStageToPublishingReauthorizationFinished(
        brandToken: Token<BRAND>,
    ): ProductAutoCreationAndStatusSyncMigrationStage {
        val brandLinkId = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findActiveByBrandToken(session, brandToken)?.id
        }

        requireRequestNotNull(brandLinkId) { "No active brand link for $brandToken" }

        return completeMigrationStage(
            brandLinkId = brandLinkId,
            migrationStageToComplete = REAUTHORIZATION_FINISHED,
        )
    }

    fun completeMigrationStage(
        brandLinkId: Id<DbBrandLink>,
        migrationStageToComplete: ProductAutoCreationAndStatusSyncMigrationStage,
        importProductsToFaireAs: ProductCreationLifecycleState? = null,
    ): ProductAutoCreationAndStatusSyncMigrationStage {
        // We allow complete of the stage not matter what the migration stage a brand is current at.
        requireRequest(migrationStageToComplete in VALID_MIGRATION_STAGE_TO_STORE) {
            "Only one of the $VALID_MIGRATION_STAGE_TO_STORE" +
                " migration stage is allowed to complete, but requested to complete [$migrationStageToComplete]."
        }

        return transactor.callPrimary { session ->
            val lastCompletedStage = markMigrateStageAsCompleted(session, brandLinkId, migrationStageToComplete)

            val dbBrandLink = session.load(brandLinkId)
            maybeSetImportProductsToFaireAsPreference(session, dbBrandLink, lastCompletedStage, importProductsToFaireAs)
            runCompletedStageSideEffects(session, dbBrandLink, lastCompletedStage)
            resetPostForceMigrationRequirementsAfterLastStage(session, dbBrandLink, lastCompletedStage)

            return@callPrimary lastCompletedStage
        }
    }

    private fun resetPostForceMigrationRequirementsAfterLastStage(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        lastCompletedStage: ProductAutoCreationAndStatusSyncMigrationStage,
    ) {
        if (lastCompletedStage == IMPORT_PREFERENCE_SETUP_FINISHED &&
            dbBrandLink.releaseStatuses?.requiresPostForceMigrationTasks == true
        ) {
            logger.info("Brand ${dbBrandLink.faire_brand.token} has completed post force migration tasks")
            dbBrandLink.releaseStatuses!!.unmarkRequiresPostForceMigrationTasks()
            session.update(dbBrandLink)
        }
    }

    fun getRedirectPathIfExistingBrandEligibleForMigration(brandToken: Token<BRAND>): String? {
        val releaseStatusBucket = productAutoCreationAndStatusSyncReleaseHelper.getBucketForBrand(brandToken)

        if (releaseStatusBucket == ReleaseStatusBucket.EXISTING_INTEGRATIONS) {
            return "migration-review-publishing"
        }

        return null
    }

    private fun markMigrateStageAsCompleted(
        session: WriteSession,
        brandLinkId: Id<DbBrandLink>,
        migrationStageToComplete: ProductAutoCreationAndStatusSyncMigrationStage,
    ): ProductAutoCreationAndStatusSyncMigrationStage {
        var dbMigrationStage = ProductAutoCreationAndStatusSyncMigrationStageQueries.findByBrandLinkToken(
            session = session,
            brandLinkId = brandLinkId,
        )

        if (dbMigrationStage == null) {
            dbMigrationStage = dbMigrationStageFactory.create(
                session = session,
                brandLinkId = brandLinkId,
            )
        }

        dbMigrationStage.markMigrationStageComplete(
            session = session,
            migrationStageToComplete = migrationStageToComplete,
            completedAt = clock.currentInstant(),
        )

        val lastCompletedStage = dbMigrationStage.getLastCompletedMigrationStage()
        return lastCompletedStage
    }

    private fun maybeSetImportProductsToFaireAsPreference(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        lastCompletedStage: ProductAutoCreationAndStatusSyncMigrationStage,
        importProductsToFaireAs: ProductCreationLifecycleState?,
    ) {
        if (lastCompletedStage in RELEASE_STAGES) {
            // Default to PUBLISHED if not specified by the user
            dbBrandLink.importProductsToFaireAs = importProductsToFaireAs ?: ProductCreationLifecycleState.PUBLISHED
            session.update(dbBrandLink)
        }
    }

    private fun runCompletedStageSideEffects(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        completedStage: ProductAutoCreationAndStatusSyncMigrationStage,
    ) {
        val releaseBucket = productAutoCreationAndStatusSyncReleaseHelper.getBucketForBrandLink(session, dbBrandLink)

        when (releaseBucket) {
            ReleaseStatusBucket.EXISTING_INTEGRATIONS -> {
                runCompletedStageSideEffectsForExistingLowRiskBrand(session, dbBrandLink, completedStage)
            }
            ReleaseStatusBucket.EXISTING_HIGH_RISK_INTEGRATIONS,
            ReleaseStatusBucket.NOT_BUCKETED,
            ReleaseStatusBucket.NEW_INTEGRATIONS,
            ReleaseStatusBucket.LEGACY_HIGH_RISK_INTEGRATIONS,
            ReleaseStatusBucket.RELEASE_STATUS_BUCKET_UNKNOWN,
            ReleaseStatusBucket.LEGACY_LOW_RISK_INTEGRATIONS,
            -> Unit // should never hit this case
        }
    }

    private fun runCompletedStageSideEffectsForExistingLowRiskBrand(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        completedStage: ProductAutoCreationAndStatusSyncMigrationStage,
    ) {
        if (completedStage == IMPORT_PREFERENCE_SETUP_FINISHED) {
            requireRequestNotNull(dbBrandLink.importProductsToFaireAs) {
                "importProductsToFaireAs is not set for $dbBrandLink"
            }

            productAutoCreationAndStatusSyncReleaseHelper.recordReleaseStatusForExistingBrandLink(
                session = session,
                dbBrandLink = dbBrandLink,
            )

            showSuccessBanner(session, dbBrandLink)

            val publishDelay = settings.get(
                identifier = dbBrandLink.faire_brand.token,
                setting = SHOPIFY_PRODUCT_AUTO_SYNC_EXISTING_LOW_RISK_INTEGRATIONS_V2_UNLINK_PRODUCTS_DELAY,
            )

            jobPublisher.publish(
                MarkUnmatchedPosProductsAsDoNotImportJob(
                    posLinkId = dbBrandLink.pos_link.id,
                    faireBrandToken = dbBrandLink.faire_brand.token,
                ),
            )

            jobPublisher.delayedPublish(
                RemoveFaireSalesChannelsForShopifyProductsJob(
                    posLinkToken = dbBrandLink.pos_link.token,
                    faireBrandToken = dbBrandLink.faire_brand.token,
                    isScheduledSalesChannelRemoval = true,
                ),
                publishAt = clock.currentDateTime().plus(publishDelay),
            )
        } else if (completedStage == PUBLISHING_REVIEW_FINISHED) {
            jobPublisher.publish(
                RemoveFaireSalesChannelsForShopifyProductsJob(
                    posLinkToken = dbBrandLink.pos_link.token,
                    faireBrandToken = dbBrandLink.faire_brand.token,
                    isScheduledSalesChannelRemoval = false,
                ),
            )
        }
    }

    private fun showSuccessBanner(session: WriteSession, dbBrandLink: DbBrandLink) {
        shopifySalesChannelBannerService.createOrResetBanner(
            session = session,
            dbBrandLink = dbBrandLink,
            bannerType = SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION,
        )
    }
}
