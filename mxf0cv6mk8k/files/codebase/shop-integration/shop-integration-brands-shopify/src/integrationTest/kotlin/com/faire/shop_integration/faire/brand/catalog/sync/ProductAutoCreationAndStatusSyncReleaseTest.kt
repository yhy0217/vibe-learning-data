package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.get
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.ShopifySalesChannelBannerType.UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBannerService
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Set of tests that validate the release of product auto creation and status sync features.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductAutoCreationAndStatusSyncReleaseTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBannerService: ShopifySalesChannelBannerService

    @BeforeEach
    fun setUp() {
        toggleFeatureForNewIntegrations(enabled = false)
    }

    @Test
    fun `when a new brand is created and the feature is released, the release status is recorded as released`() {
        toggleFeatureForNewIntegrations(enabled = true)
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isTrue()
        assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isTrue()
    }

    @Test
    fun `when a brand link is created and the feature is not released, the release status is recorded as not released`() {
        toggleFeatureForNewIntegrations(enabled = false)
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isFalse()
        assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isFalse()
    }

    @Test
    fun `the feature can be rolled back for a new brand`() {
        toggleFeatureForNewIntegrations(enabled = true)
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isTrue()
        assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isTrue()

        toggleFeatureForNewIntegrations(enabled = false)

        transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.get(brandPosTester.getBrandLinkId())!!
            assertThat(dbBrandLink.releaseStatuses!!.productAutoCreationAndStatusSyncReleased).isTrue()
        }

        // even though the recorded release status is true, the feature is not enabled for the brand because the setting
        // is false
        assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isFalse()
        assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isFalse()
    }

    @Test
    fun `when relinking a brand link, the release status is not updated`() {
        toggleFeatureForNewIntegrations(enabled = false)

        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        relinkBrandPos(brandPosTester, beforeRelink = { toggleFeatureForNewIntegrations(enabled = true) })

        assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isFalse()
        assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isFalse()
    }

    /**
     * This scenario happens when an existing brand relinks their Shopify store. In this case, we want to ensure that the
     * release status is not updated.
     */
    @Test
    fun `when relinking a brand link and there's no previous release status, no release status is recorded`() {
        toggleFeatureForNewIntegrations(enabled = false)

        // as the feature is disabled the release status record is not created
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.get(brandPosTester.getBrandLinkId())!!
            assertThat(dbBrandLink.releaseStatuses).isNull()
        }

        // at this point, as the existing brand link is being relinked, the release status record must not created even if
        // the feature is enabled for the brand
        relinkBrandPos(brandPosTester, beforeRelink = { toggleFeatureForNewIntegrations(enabled = true) })

        assertThat(releaseHelper.isReleasedForBrand(brandPosTester.brandToken)).isFalse()
        assertThat(releaseHelper.isReleasedForPosLink(brandPosTester.posLinkToken!!)).isFalse()
        transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.get(brandPosTester.getBrandLinkId())!!
            assertThat(dbBrandLink.releaseStatuses).isNull()
        }
    }

    @Test
    fun `when the feature is released for an existing brand, the update banner is dismissed`() {
        toggleFeatureForNewIntegrations(enabled = false)
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        createUpdateToEnableProductAutoSyncBanner(brandPosTester)

        assertThat(
            shopifySalesChannelBannerService.shouldShowBanner(
                bannerType = UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC,
                brandLinkId = brandPosTester.getBrandLinkId(),
            ),
        ).isTrue()

        transactor.callPrimary { session ->
            releaseHelper.recordReleaseStatusForExistingBrandLink(
                session,
                dbBrandLink = session.load(brandPosTester.getBrandLinkId()),
            )
        }

        assertThat(
            shopifySalesChannelBannerService.shouldShowBanner(
                bannerType = UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC,
                brandLinkId = brandPosTester.getBrandLinkId(),
            ),
        ).isFalse()
    }

    private fun relinkBrandPos(brandPosTester: BrandsPosTester, beforeRelink: () -> Unit) {
        brandPosTester.unlinkPos()

        beforeRelink()

        shopifyAppLinker.installSalesChannelApp(brandPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandPosTester.brandToken,
            shopifyStoreId = brandPosTester.posMerchantId,
        )
    }

    private fun toggleFeatureForNewIntegrations(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            enabled,
        )
    }

    private fun createUpdateToEnableProductAutoSyncBanner(brandPosTester: BrandsPosTester) {
        // creating the banner this way, because we'll run a backfill to create it in production, so there's no event that
        // triggers the creation of the banner.
        transactor.callPrimary { session ->
            shopifySalesChannelBannerService.createOrResetBanner(
                session,
                dbBrandLink = session.load(brandPosTester.getBrandLinkId()),
                bannerType = UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC,
            )
        }
    }
}
