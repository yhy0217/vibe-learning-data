package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PREORDER_KEYWORD = "preorder"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class EnabledPreorderSyncSettingFinderTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var enabledPreorderSyncSettingFinder: EnabledPreorderSyncSettingFinder

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester().getBrandLinkId()
    }

    @Test
    fun `finds the setting when the brand syncs preorders as preorders`() {
        createSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        assertThat(findEnabledSettingMode()).isEqualTo(PreorderProductSyncMode.SYNC_AS_PREORDER)
    }

    @Test
    fun `finds no setting when the brand syncs preorders as available to ship`() {
        createSetting(PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP)

        assertThat(findEnabledSettingMode()).isNull()
    }

    @Test
    fun `finds no setting when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        createSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        assertThat(findEnabledSettingMode()).isNull()
    }

    @Test
    fun `finds no setting when the brand saved no preorder sync settings`() {
        assertThat(findEnabledSettingMode()).isNull()
    }

    private fun findEnabledSettingMode(): PreorderProductSyncMode? {
        return transactor.callPrimaryReadOnly { session ->
            enabledPreorderSyncSettingFinder.findEnabledSetting(session, session.load(brandLinkId))?.preorderProductSyncMode
        }
    }

    private fun createSetting(mode: PreorderProductSyncMode) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                mode = mode,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf(PREORDER_KEYWORD)),
            )
        }
    }
}
