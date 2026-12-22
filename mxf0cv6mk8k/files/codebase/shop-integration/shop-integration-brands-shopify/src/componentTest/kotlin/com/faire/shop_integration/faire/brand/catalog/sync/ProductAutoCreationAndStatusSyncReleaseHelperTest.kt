package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.LowRiskExistingIntegrationsMigrationFlow
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper.ReleaseStatusInfo
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkReleaseStatuses
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductAutoCreationAndStatusSyncReleaseHelperTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var releaseStatusesFactory: DbBrandLinkReleaseStatuses.Factory

    @Inject
    private lateinit var migratorService: TestMigratorService

    @BeforeEach
    fun setup() {
        migratorService.startService()
        toggleFeatureForNewIntegrations(enabled = false)
    }

    @Test
    fun `release status is released if new brand is created and the feature is released`() {
        toggleFeatureForNewIntegrations(enabled = true)
        val brandToken = buildBrandLink().brandToken
        assertThat(releaseStatusInfo(brandToken).isReleased).isTrue()
    }

    @Test
    fun `release status is not released if new brand is created and the feature is not released`() {
        toggleFeatureForNewIntegrations(enabled = false)
        val brandToken = buildBrandLink().brandToken
        assertThat(releaseStatusInfo(brandToken).isReleased).isFalse()
    }

    @Test
    fun `the feature can be rolled back for a new brand`() {
        toggleFeatureForNewIntegrations(enabled = true)
        val brandToken = buildBrandLink().brandToken
        assertThat(releaseStatusInfo(brandToken).isReleased).isTrue()

        toggleFeatureForNewIntegrations(enabled = false)
        assertThat(releaseStatusInfo(brandToken).isReleased).isFalse()
    }

    @Test
    fun `brand is not bucketed when it has no active brand link`() {
        val brandToken = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester().brandToken
        assertThat(releaseStatusInfo(brandToken).bucket).isEqualTo(ReleaseStatusBucket.NOT_BUCKETED)
    }

    @Test
    fun `brand is bucketed into NEW_INTEGRATIONS when feature has been rolled out for new integrations`() {
        toggleFeatureForNewIntegrations(enabled = true)
        val brandToken = buildBrandLink().brandToken
        assertThat(releaseStatusInfo(brandToken).bucket).isEqualTo(ReleaseStatusBucket.NEW_INTEGRATIONS)
    }

    @Test
    fun `brand is bucketed into EXISTING_INTEGRATIONS when the feature has not been rolled out for new integrations`() {
        toggleFeatureForNewIntegrations(enabled = false)
        val brandToken = buildBrandLink().brandToken
        assertThat(releaseStatusInfo(brandToken).bucket).isEqualTo(ReleaseStatusBucket.EXISTING_INTEGRATIONS)
    }

    @Test
    fun `lowRiskExistingIntegrationsMigrationFlow is null for brand with new integration`() {
        toggleFeatureForNewIntegrations(enabled = true)
        val info = releaseStatusInfo(buildBrandLink().brandToken)

        assertThat(releaseHelper.getLowRiskExistingIntegrationMigrationFlow(info.bucket)).isNull()
        assertThat(info.bucket).isEqualTo(ReleaseStatusBucket.NEW_INTEGRATIONS)
    }

    @Test
    fun `lowRiskExistingIntegrationsMigrationFlow is V2 for brand with an existing integration`() {
        toggleFeatureForNewIntegrations(enabled = false)
        val info = releaseStatusInfo(buildBrandLink().brandToken)

        assertThat(releaseHelper.getLowRiskExistingIntegrationMigrationFlow(info.bucket))
            .isEqualTo(LowRiskExistingIntegrationsMigrationFlow.V2)
        assertThat(info.bucket).isEqualTo(ReleaseStatusBucket.EXISTING_INTEGRATIONS)
    }

    @Test
    fun `brands migrated to V2 forcefully require post migration tasks until FE migration is completed`() {
        val brandPosTester = buildBrandLink()
        val brandLinkId = brandPosTester.getBrandLinkId()
        releaseBrandLinkForExistingIntegration(brandLinkId)
        togglePostForceMigrationRequirements(brandLinkId, requiresPostForceMigrationTasks = true)

        val infoWithPostMigrationTasksPending = releaseStatusInfo(brandPosTester.brandToken)
        assertThat(infoWithPostMigrationTasksPending.isReleased).isTrue()
        assertThat(infoWithPostMigrationTasksPending.requiresPostForceMigrationTasks).isTrue()
        assertThat(infoWithPostMigrationTasksPending.bucket).isEqualTo(ReleaseStatusBucket.EXISTING_INTEGRATIONS)

        togglePostForceMigrationRequirements(brandLinkId, requiresPostForceMigrationTasks = false)
        val infoAfterFeMigrationCompleted = releaseStatusInfo(brandPosTester.brandToken)

        assertThat(infoAfterFeMigrationCompleted.isReleased).isTrue()
        assertThat(infoAfterFeMigrationCompleted.requiresPostForceMigrationTasks).isFalse()
        assertThat(infoAfterFeMigrationCompleted.bucket).isEqualTo(ReleaseStatusBucket.EXISTING_INTEGRATIONS)
    }

    private fun releaseStatusInfo(brandToken: Token<BRAND>): ReleaseStatusInfo = releaseHelper.getReleaseStatusInfo(brandToken)

    private fun buildBrandLink() = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

    private fun releaseBrandLinkForExistingIntegration(brandLinkId: Id<DbBrandLink>) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            if (dbBrandLink.releaseStatuses == null) {
                dbBrandLink.releaseStatuses = releaseStatusesFactory.create(
                    session = session,
                    brandLink = dbBrandLink,
                )
            }
            dbBrandLink.releaseStatuses!!.releaseProductAutoCreationAndStatusSyncForExistingIntegration()
            session.update(dbBrandLink)
        }
    }

    private fun togglePostForceMigrationRequirements(brandLinkId: Id<DbBrandLink>, requiresPostForceMigrationTasks: Boolean) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            if (requiresPostForceMigrationTasks) {
                dbBrandLink.releaseStatuses!!.markRequiresPostForceMigrationTasks()
            } else {
                dbBrandLink.releaseStatuses!!.unmarkRequiresPostForceMigrationTasks()
            }
            session.update(dbBrandLink)
        }
    }

    private fun toggleFeatureForNewIntegrations(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            enabled,
        )
    }
}
