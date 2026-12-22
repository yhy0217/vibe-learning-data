package com.faire.shop_integration.link.internal

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class InternalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `missing brand token returns a bad request`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        assertThatCode {
            brandsPosTester.getShopifyProductAutoCreationAndStatusSyncReleaseStatus(null)
        }.isBadRequest("brand token is required")
    }

    @Test
    fun `brand without shopify link returns NOT_BUCKETED`() {
        val notLinkedTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        with(notLinkedTester.getShopifyProductAutoCreationAndStatusSyncReleaseStatus()) {
            assertThat(releaseStatusBucket).isEqualTo(
                ReleaseStatusBucket.NOT_BUCKETED,
            )
            assertThat(isReleased).isFalse()
        }
    }

    @Test
    fun `brand that integrated after product auto creation and status sync feature returns NEW_INTEGRATIONS`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        with(brandsPosTester.getShopifyProductAutoCreationAndStatusSyncReleaseStatus()) {
            assertThat(releaseStatusBucket).isEqualTo(
                ReleaseStatusBucket.NEW_INTEGRATIONS,
            )
            assertThat(isReleased).isTrue()
        }
    }

    @Test
    fun `brand that integrated before product auto creation and status sync feature returns EXISTING_INTEGRATIONS`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        with(brandsPosTester.getShopifyProductAutoCreationAndStatusSyncReleaseStatus()) {
            assertThat(releaseStatusBucket).isEqualTo(
                ReleaseStatusBucket.EXISTING_INTEGRATIONS,
            )
            assertThat(isReleased).isFalse()
        }
    }
}
