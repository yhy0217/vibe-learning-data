package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncSettingsReaderTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testDataCreator: PreorderSyncSettingTestDataCreator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var reader: PreorderSyncSettingsReader

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = testDataCreator.createBrandLinkId(shopifyStoreId = "preorder-sync-reader-shop")
    }

    @Test
    fun `returns null when the brand has no preorder sync settings`() {
        assertThat(read(brandLinkId)).isNull()
    }

    @Test
    fun `returns null for saved settings when the toggle is off for the brand`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.PREORDER_APP)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        assertThat(read(brandLinkId)).isNull()
    }

    @Test
    fun `reads settings that sync as available to ship with one source`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.PREORDER_APP)

        assertThat(read(brandLinkId)).isEqualTo(
            PreorderSyncSettings(
                preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
                preorderSignalSources = listOf(
                    PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.PREORDER_APP),
                ),
            ),
        )
    }

    @Test
    fun `returns each keyword under its own source`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.TITLE, keywords = listOf("preorder"))
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.TAGS, keywords = listOf("pre-order", "soon"))

        assertThat(read(brandLinkId)?.preorderSignalSources).containsExactly(
            PreorderSignalSourceProto(
                source = PreorderSignalSourceProto.Source.TITLE,
                preorderKeywords = listOf("preorder"),
            ),
            PreorderSignalSourceProto(
                source = PreorderSignalSourceProto.Source.TAGS,
                preorderKeywords = listOf("pre-order", "soon"),
            ),
        )
    }

    @Test
    fun `does not return another brand's settings`() {
        val otherBrandLinkId = testDataCreator.createBrandLinkId(shopifyStoreId = "preorder-sync-reader-other-shop")
        val otherSettingId = testDataCreator.createSetting(
            brandLinkId = otherBrandLinkId,
            preorderProductSyncMode = PreorderProductSyncMode.SYNC_AS_PREORDER,
        )
        testDataCreator.addSignalSource(otherSettingId, PreorderSignalSource.TAGS, keywords = listOf("other"))
        val settingId = testDataCreator.createSetting(brandLinkId)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.TITLE, keywords = listOf("mine"))

        assertThat(read(brandLinkId)).isEqualTo(
            PreorderSyncSettings(
                preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
                preorderSignalSources = listOf(
                    PreorderSignalSourceProto(
                        source = PreorderSignalSourceProto.Source.TITLE,
                        preorderKeywords = listOf("mine"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `reads every settings field`() {
        val settingId = testDataCreator.createSetting(
            brandLinkId = brandLinkId,
            preorderProductSyncMode = PreorderProductSyncMode.SYNC_AS_PREORDER,
            unsupportedPreorderSourceFeedback = "We use a spreadsheet",
            missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
            defaultShipWindowStartDaysAfterBecomingPreorder = 30,
            defaultShipWindowEndDaysAfterStart = 14,
            orderDeadline = PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = 7,
            sellingPlanMatchHandling = SellingPlanMatchHandling.FLAG_FOR_REVIEW,
        )
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.OTHER)

        assertThat(read(brandLinkId)).isEqualTo(
            PreorderSyncSettings(
                preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
                preorderSignalSources = listOf(
                    PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.OTHER),
                ),
                missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
                defaultShipWindowStartDaysAfterBecomingPreorder = 30,
                defaultShipWindowEndDaysAfterStart = 14,
                orderDeadline = PreorderSyncSettings.OrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
                orderDeadlineDaysBeforeShipWindow = 7,
                unsupportedPreorderSourceFeedback = "We use a spreadsheet",
                sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.FLAG_FOR_REVIEW,
            ),
        )
    }

    @Test
    fun `returns sources and keywords in insertion order`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.THEME_TEMPLATE, keywords = listOf("b", "a"))
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.DESCRIPTION, keywords = listOf("z", "y"))

        val preorderSignalSources = read(brandLinkId)?.preorderSignalSources.orEmpty()

        assertThat(preorderSignalSources.map { source -> source.source }).containsExactly(
            PreorderSignalSourceProto.Source.THEME_TEMPLATE,
            PreorderSignalSourceProto.Source.DESCRIPTION,
        )
        assertThat(preorderSignalSources.map { source -> source.preorderKeywords }).containsExactly(
            listOf("b", "a"),
            listOf("z", "y"),
        )
    }

    @Test
    fun `leaves out soft-deleted sources and keywords`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        val tagsSourceId = testDataCreator.addSignalSource(
            settingId = settingId,
            source = PreorderSignalSource.TAGS,
            keywords = listOf("preorder", "removed"),
        )
        val titleSourceId = testDataCreator.addSignalSource(settingId, PreorderSignalSource.TITLE, listOf("title"))
        testDataCreator.softDeleteKeyword(tagsSourceId, "removed")
        testDataCreator.softDeleteSignalSource(titleSourceId)

        assertThat(read(brandLinkId)?.preorderSignalSources).containsExactly(
            PreorderSignalSourceProto(
                source = PreorderSignalSourceProto.Source.TAGS,
                preorderKeywords = listOf("preorder"),
            ),
        )
    }

    private fun read(brandLinkId: Id<DbBrandLink>): PreorderSyncSettings? {
        return transactor.callPrimaryReadOnly { session -> reader.read(session, session.load(brandLinkId)) }
    }
}
