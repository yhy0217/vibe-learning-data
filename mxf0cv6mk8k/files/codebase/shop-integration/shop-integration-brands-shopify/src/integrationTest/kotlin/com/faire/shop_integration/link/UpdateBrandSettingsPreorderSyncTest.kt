package com.faire.shop_integration.link

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class UpdateBrandSettingsPreorderSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder
            .get()
            .buildBrandTester()
    }

    @Test
    fun `saved preorder sync settings are returned by the update and by a later read`() {
        val preorderSyncSettings = PreorderSyncSettings(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            preorderSignalSources = listOf(
                PreorderSignalSource(
                    source = PreorderSignalSource.Source.TAGS,
                    preorderKeywords = listOf("preorder"),
                ),
            ),
            missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.IMPORT_AS_DRAFT,
            orderDeadline = PreorderSyncSettings.OrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
        )

        val updatedSettings = brandsPosTester.updateBrandSettings { currentSettings ->
            currentSettings.copy(preorderSyncSettings = preorderSyncSettings)
        }

        assertThat(updatedSettings.preorderSyncSettings).isEqualTo(preorderSyncSettings)
        assertThat(brandsPosTester.getBrandSettings().preorderSyncSettings).isEqualTo(preorderSyncSettings)
    }

    @Test
    fun `invalid preorder sync settings are rejected`() {
        val currentSettings = brandsPosTester.getBrandSettings()

        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = currentSettings.copy(preorderSyncSettings = PreorderSyncSettings()),
                ),
            )
        }.isBadRequest("preorderProductSyncMode is required")
    }
}
