package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_PRODUCT_AUTO_SYNC_EXISTING_LOW_RISK_INTEGRATIONS_V2_UNLINK_PRODUCTS_DELAY
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.IMPORT_PREFERENCE_SETUP_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.MIGRATION_NOT_STARTED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_MIGRATION_STAGE_UNKNOWN
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.PUBLISHING_REVIEW_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.REAUTHORIZATION_FINISHED
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBannerService
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import java.util.concurrent.TimeUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductAutoCreationAndStatusSyncMigrationStageHelperTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var migrationStageHelper: ProductAutoCreationAndStatusSyncMigrationStageHelper

    @Inject
    private lateinit var releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    private lateinit var brandPosTester: BrandsPosTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBannerService: ShopifySalesChannelBannerService

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

    @Inject
    private lateinit var migratorService: TestMigratorService

    @BeforeEach
    fun setup() {
        migratorService.startService()
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        disableFeatureForNewIntegrations()
    }

    @Test
    fun `can correctly complete migration stage for a low risk existing integration brand migration flow`() {
        val delay = Duration.standardMinutes(5)
        settingsMutator.writeSingleValue(
            SHOPIFY_PRODUCT_AUTO_SYNC_EXISTING_LOW_RISK_INTEGRATIONS_V2_UNLINK_PRODUCTS_DELAY,
            delay,
        )

        // No record exists on migrationStage table initially
        assertThatBrandMigrationStageIsNotStarted()

        // record INTRO_FINISHED on migrationStage table
        val introFinishedTimestamp = advanceOneMinAndGetCurrentInstant()
        assertThat(completeStage(INTRO_FINISHED)).isEqualTo(INTRO_FINISHED)

        assertThatBrandMigrationStageIs(INTRO_FINISHED, introFinishedTimestamp)

        // record REAUTHORIZATION_FINISHED on migrationStage table
        val reauthorizationFinishedTimestamp = advanceOneMinAndGetCurrentInstant()
        assertThat(completeStage(REAUTHORIZATION_FINISHED)).isEqualTo(REAUTHORIZATION_FINISHED)

        assertThatBrandMigrationStageIs(REAUTHORIZATION_FINISHED, reauthorizationFinishedTimestamp)

        // Record IMPORT_PREFERENCE_SETUP_FINISHED on migrationStage table
        val importPreferenceSetupFinishedAt = advanceOneMinAndGetCurrentInstant()
        assertThat(completeStage(IMPORT_PREFERENCE_SETUP_FINISHED)).isEqualTo(IMPORT_PREFERENCE_SETUP_FINISHED)

        assertThatBrandMigrationStageIs(IMPORT_PREFERENCE_SETUP_FINISHED, importPreferenceSetupFinishedAt)
        assertMigrationBannerVisibility(visible = true)

        assertThatSalesChannelExclusionJobDelayed(delay)

        // record PUBLISHING_REVIEW_FINISHED on migrationStage table
        val publishingReviewFinishedTimestamp = advanceOneMinAndGetCurrentInstant()
        assertThat(completeStage(PUBLISHING_REVIEW_FINISHED)).isEqualTo(PUBLISHING_REVIEW_FINISHED)

        assertThatBrandMigrationStageIs(PUBLISHING_REVIEW_FINISHED, publishingReviewFinishedTimestamp)
        assertThatSalesChannelExclusionJob(wasCalled = true)
    }

    @Test
    fun `mark products not import job is published after completing IMPORT_PREFERENCE_SETUP_FINISHED for low risk existing integration brands`() {
        assertThatBrandMigrationStageIsNotStarted()

        assertThat(completeStage(IMPORT_PREFERENCE_SETUP_FINISHED)).isEqualTo(IMPORT_PREFERENCE_SETUP_FINISHED)

        assertThatDoNotImportProductsJob()
    }

    @Test
    fun `time delay until removing unlinked products can be adjusted through the setting`() {
        val delay = Duration.standardMinutes(10)
        settingsMutator.writeSingleValue(
            SHOPIFY_PRODUCT_AUTO_SYNC_EXISTING_LOW_RISK_INTEGRATIONS_V2_UNLINK_PRODUCTS_DELAY,
            delay,
        )

        // Record IMPORT_PREFERENCE_SETUP_FINISHED on migrationStage table
        assertThat(completeStage(IMPORT_PREFERENCE_SETUP_FINISHED)).isEqualTo(IMPORT_PREFERENCE_SETUP_FINISHED)

        assertThatSalesChannelExclusionJobDelayed(delay)
    }

    @Test
    fun `should return the migration stage as completed if it has already been completed`() {
        // No record exists on migrationStage table initially
        assertThatBrandMigrationStageIsNotStarted()

        // record INTRO_FINISHED on migrationStage table
        val introFinishedTimestamp = advanceOneMinAndGetCurrentInstant()
        assertThat(completeStage(INTRO_FINISHED)).isEqualTo(INTRO_FINISHED)

        assertThatBrandMigrationStageIs(INTRO_FINISHED, introFinishedTimestamp)

        // try record another INTRO_FINISHED on migrationStage table
        advanceOneMinAndGetCurrentInstant()
        completeStage(INTRO_FINISHED)
        assertThatBrandMigrationStageIs(INTRO_FINISHED, introFinishedTimestamp)
    }

    @Test
    fun `should not complete migration stage for a brand if new migration stage is not valid`() {
        // No record exists on migrationStage table initially
        assertThatBrandMigrationStageIsNotStarted()

        // try record NOT_STARTED on migrationStage table
        advanceOneMinAndGetCurrentInstant()
        assertThatThrownBy {
            completeStage(MIGRATION_NOT_STARTED)
        }.isBadRequest(
            "Only one of the [INTRO_FINISHED, REAUTHORIZATION_FINISHED, PUBLISHING_REVIEW_FINISHED, " +
                "IMPORT_PREFERENCE_SETUP_FINISHED] " +
                "migration stage is allowed to complete, but requested to complete [MIGRATION_NOT_STARTED].",
        )
    }

    @Test
    fun `can complete a migration stage for a brand no matter what migration stage is currently at`() {
        val migrationStage = IMPORT_PREFERENCE_SETUP_FINISHED

        // No record exists on migrationStage table initially
        assertThatBrandMigrationStageIsNotStarted()

        val importPreferenceSetupFinishedTimestamp = advanceOneMinAndGetCurrentInstant()
        assertThat(completeStage(migrationStage)).isEqualTo(migrationStage)

        assertThatBrandMigrationStageIs(migrationStage, importPreferenceSetupFinishedTimestamp)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `brand will be released and mark importProductsToFaireAs properly if user specifies it`(
        importProductsToFaireAs: Boolean,
    ) {
        val migrationStage = IMPORT_PREFERENCE_SETUP_FINISHED

        // No record exists on migrationStage table initially
        assertThatBrandMigrationStageIsNotStarted()

        val migrationStageFinishedTimestamp = advanceOneMinAndGetCurrentInstant()
        assertThat(completeStage(migrationStage, importProductsToFaireAs)).isEqualTo(migrationStage)

        assertThatBrandMigrationStageIs(
            migrationStage = migrationStage,
            completedAt = migrationStageFinishedTimestamp,
            importProductsToFaireAs = if (importProductsToFaireAs) PUBLISHED else DRAFT,
        )
    }

    @Test
    fun `sales channel exclusion job will not be triggered for a brand released as a new integration`() {
        releaseFeatureForNewIntegration()
        // record PUBLISHING_REVIEW_FINISHED on migrationStage table
        assertThat(completeStage(PUBLISHING_REVIEW_FINISHED)).isEqualTo(PUBLISHING_REVIEW_FINISHED)
        assertThatSalesChannelExclusionJob(wasCalled = false)
    }

    @Test
    fun `sales channel exclusion job will be triggered after publishing review finished`() {
        // record PUBLISHING_REVIEW_FINISHED on migrationStage table
        assertThat(completeStage(PUBLISHING_REVIEW_FINISHED)).isEqualTo(PUBLISHING_REVIEW_FINISHED)
        assertThatSalesChannelExclusionJob(wasCalled = true)
    }

    @Test
    fun `brand requiring post force migration tasks no longer does so after completing IMPORT_PREFERENCE_SETUP_FINISHED`() {
        assertThatBrandMigrationStageIsNotStarted()
        assertIfBrandRequiresPostForceMigrationTasks(requiresPostForceMigrationTasks = false)

        markBrandAsMigratedAndRequiringPostForceMigrationTasks()

        assertIfBrandRequiresPostForceMigrationTasks(requiresPostForceMigrationTasks = true)

        // A stage other than IMPORT_PREFERENCE_SETUP_FINISHED does not clear the flag
        assertThat(completeStage(REAUTHORIZATION_FINISHED)).isEqualTo(REAUTHORIZATION_FINISHED)

        assertIfBrandRequiresPostForceMigrationTasks(requiresPostForceMigrationTasks = true)

        // IMPORT_PREFERENCE_SETUP_FINISHED does clear the flag
        assertThat(completeStage(IMPORT_PREFERENCE_SETUP_FINISHED)).isEqualTo(IMPORT_PREFERENCE_SETUP_FINISHED)

        assertIfBrandRequiresPostForceMigrationTasks(requiresPostForceMigrationTasks = false)
    }

    private fun completeStage(
        migrationStage: ProductAutoCreationAndStatusSyncMigrationStage,
        importProductsToFaireAs: Boolean = true,
    ): ProductAutoCreationAndStatusSyncMigrationStage {
        return migrationStageHelper.completeMigrationStage(
            brandLinkId = brandPosTester.getBrandLinkId(),
            migrationStageToComplete = migrationStage,
            importProductsToFaireAs = if (importProductsToFaireAs) PUBLISHED else DRAFT,
        )
    }

    private fun advanceOneMinAndGetCurrentInstant(): Instant {
        clock.advance(1, TimeUnit.MINUTES)
        return clock.currentInstant()
    }

    private fun assertThatBrandMigrationStageIsNotStarted() {
        transactor.callPrimaryReadOnly { session ->
            val dbMigrationStage = ProductAutoCreationAndStatusSyncMigrationStageQueries.findByBrandLinkToken(
                session,
                brandPosTester.getBrandLinkId(),
            )

            assertThat(dbMigrationStage).isNull()
        }
        assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isFalse()
        assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isFalse()
    }

    private fun assertThatBrandMigrationStageIs(
        migrationStage: ProductAutoCreationAndStatusSyncMigrationStage,
        completedAt: Instant,
        importProductsToFaireAs: BrandCatalogImport.ProductCreationLifecycleState = PUBLISHED,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbMigrationStage = ProductAutoCreationAndStatusSyncMigrationStageQueries.findByBrandLinkToken(
                session,
                brandPosTester.getBrandLinkId(),
            )!!

            when (migrationStage) {
                INTRO_FINISHED -> {
                    assertThat(dbMigrationStage.introFinishedAt).isEqualTo(completedAt)
                    assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isFalse()
                    assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isFalse()
                }

                REAUTHORIZATION_FINISHED -> {
                    assertThat(dbMigrationStage.reauthorizationFinishedAt).isEqualTo(completedAt)
                    assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isFalse()
                    assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isFalse()
                }

                PUBLISHING_REVIEW_FINISHED -> {
                    assertThat(dbMigrationStage.publishingReviewFinishedAt).isEqualTo(completedAt)
                    assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isTrue()
                    assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isTrue()
                    assertThat(session.load(brandPosTester.getBrandLinkId()).importProductsToFaireAs)
                        .isEqualTo(importProductsToFaireAs)
                }

                IMPORT_PREFERENCE_SETUP_FINISHED -> {
                    assertThat(dbMigrationStage.importPreferenceSetupFinishedAt).isEqualTo(completedAt)
                    assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isTrue()
                    assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isTrue()
                    assertThat(session.load(brandPosTester.getBrandLinkId()).importProductsToFaireAs)
                        .isEqualTo(importProductsToFaireAs)
                }

                MIGRATION_NOT_STARTED, PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_MIGRATION_STAGE_UNKNOWN -> {
                    // Intentionally left empty
                }
            }

            assertThat(
                dbMigrationStage.getLastCompletedMigrationStage(),
            ).isEqualTo(migrationStage)
        }
    }

    private fun assertThatSalesChannelExclusionJobDelayed(delay: Duration) {
        assertThatSalesChannelExclusionJob(wasCalled = false)
        with(jobPublisher.getDelayedJobsByType<RemoveFaireSalesChannelsForShopifyProductsJob>().single()) {
            assertThat(this.publishAt).isEqualTo(clock.currentDateTime().plus(delay))
        }

        clock.advance(delay.minus(Duration.standardSeconds(1)))
        jobPublisher.processDelayedJobs()
        assertThatSalesChannelExclusionJob(wasCalled = false)

        clock.advance(Duration.standardSeconds(1))
        jobPublisher.processDelayedJobs()
        assertThatSalesChannelExclusionJob(wasCalled = true)
    }

    private fun assertThatDoNotImportProductsJob() {
        val publishedJobs = jobPublisher.takePublishedJobs<MarkUnmatchedPosProductsAsDoNotImportJob>().single()

        assertThat(publishedJobs.faireBrandToken).isEqualTo(brandPosTester.brandToken)
        assertThat(publishedJobs.posLinkId).isEqualTo(brandPosTester.posLinkId!!)
    }

    private fun assertThatSalesChannelExclusionJob(wasCalled: Boolean) {
        val publishedJobs = jobPublisher.takePublishedJobs<RemoveFaireSalesChannelsForShopifyProductsJob>()

        assertThat(publishedJobs).hasSize(if (wasCalled) 1 else 0)
        if (wasCalled) {
            assertThat(publishedJobs.firstOrNull()?.faireBrandToken).isEqualTo(brandPosTester.brandToken)
            assertThat(publishedJobs.firstOrNull()?.posLinkToken).isEqualTo(brandPosTester.posLinkToken!!)
        }
    }

    private fun disableFeatureForNewIntegrations() {
        // For any newly created brandLink we have enabled the setting by default (also in testing)
        // To test existing integration we need to disable it manually
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    private fun releaseFeatureForNewIntegration() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )
        transactor.callPrimary { session ->
            releaseHelper.recordReleaseStatusForNewBrandLink(session, session.load(brandPosTester.getBrandLinkId()))
        }
    }

    private fun assertMigrationBannerVisibility(visible: Boolean) {
        linkScoping.inTokenScopedContext(brandPosTester.brandLinkToken!!, false) {
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION))
                .isEqualTo(visible)
        }
    }

    private fun markBrandAsMigratedAndRequiringPostForceMigrationTasks() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandPosTester.getBrandLinkId())
            dbBrandLink.releaseStatuses!!.releaseProductAutoCreationAndStatusSyncForExistingIntegration()
            dbBrandLink.releaseStatuses!!.markRequiresPostForceMigrationTasks()
        }
    }

    private fun assertIfBrandRequiresPostForceMigrationTasks(requiresPostForceMigrationTasks: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandPosTester.getBrandLinkId())
            assertThat(dbBrandLink.releaseStatuses!!.requiresPostForceMigrationTasks).isEqualTo(requiresPostForceMigrationTasks)
        }
    }
}
