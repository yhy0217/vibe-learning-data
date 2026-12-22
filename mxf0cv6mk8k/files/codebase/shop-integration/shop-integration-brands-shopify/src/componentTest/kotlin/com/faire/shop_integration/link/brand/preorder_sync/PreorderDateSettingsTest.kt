package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_STORE_ID = "preorder-date-settings-store"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderDateSettingsTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testDataCreator: PreorderSyncSettingTestDataCreator

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = testDataCreator.createBrandLinkId(SHOPIFY_STORE_ID)
    }

    @Test
    fun `returns null when the brand has no preorder sync settings`() {
        assertThat(read()).isNull()
    }

    @Test
    fun `brand preorder keywords hold the keywords of every selected source, including other`() {
        val settingId = testDataCreator.createSetting(brandLinkId)
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.TITLE, keywords = listOf("Pre-Order"))
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.DESCRIPTION, keywords = listOf("Presale"))
        testDataCreator.addSignalSource(settingId, PreorderSignalSource.OTHER, keywords = listOf("Made to order"))

        assertThat(read()!!.brandPreorderKeywords.compactKeywords)
            .isEqualTo(PreorderKeywords.of(listOf("Pre-Order", "Presale", "Made to order")).compactKeywords)
    }

    @Test
    fun `builds the missing ship window fallback and order deadline rule from the saved settings`() {
        testDataCreator.createSetting(
            brandLinkId = brandLinkId,
            missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
            defaultShipWindowStartDaysAfterBecomingPreorder = 30,
            defaultShipWindowEndDaysAfterStart = 14,
            orderDeadline = PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = 7,
        )

        assertThat(read()!!.missingShipWindowFallback).isEqualTo(
            PreorderMissingShipWindowFallback.DefaultShipWindow(
                startDaysAfterBecomingPreorder = 30,
                windowDays = 14,
            ),
        )
        assertThat(read()!!.orderDeadlineRule).isEqualTo(PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 7))
    }

    @Test
    fun `keeps the order deadline rule when the saved settings import undated products as drafts`() {
        testDataCreator.createSetting(
            brandLinkId = brandLinkId,
            missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT,
            orderDeadline = PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = 10,
        )

        assertThat(read()!!.missingShipWindowFallback).isEqualTo(PreorderMissingShipWindowFallback.ImportAsDraft)
        assertThat(read()!!.orderDeadlineRule).isEqualTo(PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 10))
    }

    @Test
    fun `reports an unconfigured fallback when the saved settings choose none`() {
        testDataCreator.createSetting(brandLinkId)

        assertThat(read()!!.missingShipWindowFallback).isEqualTo(PreorderMissingShipWindowFallback.FallbackNotConfigured)
        assertThat(read()!!.orderDeadlineRule).isEqualTo(PreorderOrderDeadlineRule.NO_DEADLINE)
    }

    private fun read(): PreorderDateSettings? {
        return transactor.callPrimaryReadOnly { session -> PreorderDateSettings.read(session, brandLinkId) }
    }
}
