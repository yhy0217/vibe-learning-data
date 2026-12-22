package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.link.brand.BrandLinkSettingsCRUDService
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullAllSellingPlanGroupsJob
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class BrandLinkSettingsCRUDServicePreorderSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testDataCreator: PreorderSyncSettingTestDataCreator

    @Inject
    private lateinit var brandLinkSettingsCRUDService: BrandLinkSettingsCRUDService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandLinkId: Id<DbBrandLink>

    private val preorderSyncSettings = PreorderSyncSettings(
        preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
        preorderSignalSources = listOf(
            PreorderSignalSourceProto(
                source = PreorderSignalSourceProto.Source.TAGS,
                preorderKeywords = listOf("preorder"),
            ),
        ),
    )

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = testDataCreator.createBrandLinkId(shopifyStoreId = "preorder-sync-crud-service-shop")
    }

    @Test
    fun `rejects preorder sync settings and saves nothing when the toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        assertThatThrownBy {
            updatePreorderSyncSettings(preorderSyncSettings)
        }.isBadRequest("Preorder sync preferences are not available for this brand")

        assertThat(brandLinkSettingsCRUDService.getBrandSettings(brandLinkId).preorderSyncSettings).isNull()
    }

    @Test
    fun `rejects preorder sync settings and saves nothing for a non-Shopify store`() {
        val currentSettings = brandLinkSettingsCRUDService.getBrandSettings(brandLinkId)
        transactor.callPrimary { session ->
            val dbPosLink = session.load(brandLinkId).pos_link
            dbPosLink.posType = RetailerPosType.SQUARE
            session.update(dbPosLink)
        }

        assertThatThrownBy {
            brandLinkSettingsCRUDService.updateBrandSettings(
                newSettings = currentSettings.copy(
                    shopify_settings = null,
                    preorderSyncSettings = preorderSyncSettings,
                ),
                brandLinkId = brandLinkId,
                pushAllPrices = false,
            )
        }.isBadRequest("preorderSyncSettings is only supported for Shopify stores")

        val dbPreorderSyncSetting = transactor.callPrimaryReadOnly { session ->
            BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, brandLinkId)
        }
        assertThat(dbPreorderSyncSetting).isNull()
    }

    @Test
    fun `an update that omits preorder sync settings keeps the saved ones`() {
        updatePreorderSyncSettings(preorderSyncSettings)

        updatePreorderSyncSettings(null)

        assertThat(brandLinkSettingsCRUDService.getBrandSettings(brandLinkId).preorderSyncSettings)
            .isEqualTo(preorderSyncSettings)
    }

    @Test
    fun `getting settings returns the saved preorder sync settings when the toggle is on`() {
        updatePreorderSyncSettings(preorderSyncSettings)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)

        assertThat(brandLinkSettingsCRUDService.getBrandSettings(brandLinkId).preorderSyncSettings)
            .isEqualTo(preorderSyncSettings)
    }

    @Test
    fun `getting settings leaves out the saved preorder sync settings when the toggle is off`() {
        updatePreorderSyncSettings(preorderSyncSettings)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        assertThat(brandLinkSettingsCRUDService.getBrandSettings(brandLinkId).preorderSyncSettings).isNull()
    }

    @Test
    fun `updating settings returns the saved preorder sync settings when the toggle is on`() {
        updatePreorderSyncSettings(preorderSyncSettings)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)

        assertThat(updatePreorderSyncSettings(null).preorderSyncSettings).isEqualTo(preorderSyncSettings)
    }

    @Test
    fun `updating settings leaves out the saved preorder sync settings when the toggle is off`() {
        updatePreorderSyncSettings(preorderSyncSettings)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        assertThat(updatePreorderSyncSettings(null).preorderSyncSettings).isNull()
    }

    @Test
    fun `saving sync-as-preorder settings publishes a preorder status refresh of every product`() {
        jobPublisher.runJobs(false)

        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "preorder"))

        assertThat(jobPublisher.takePublishedJobs<RefreshBrandPreorderStatusesJob>().single().brandLinkToken)
            .isEqualTo(brandLinkToken())
    }

    @Test
    fun `saving a keyword that normalizes to the same match publishes nothing`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "preorder"))
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "Pre-order"))

        assertThat(jobPublisher.takePublishedJobs<RefreshBrandPreorderStatusesJob>()).isEmpty()
    }

    @Test
    fun `changing a keyword of a selected signal source publishes a preorder status refresh`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "preorder"))
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "presale"))

        assertThat(jobPublisher.takePublishedJobs<RefreshBrandPreorderStatusesJob>()).hasSize(1)
    }

    @Test
    fun `switching from sync as preorder to available to ship publishes nothing`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "preorder"))
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(preorderSyncSettings)

        assertThat(jobPublisher.takePublishedJobs<RefreshBrandPreorderStatusesJob>()).isEmpty()
    }

    @Test
    fun `saving available-to-ship settings for a brand that never synced preorders publishes nothing`() {
        jobPublisher.runJobs(false)

        updatePreorderSyncSettings(preorderSyncSettings)

        assertThat(jobPublisher.takePublishedJobs<RefreshBrandPreorderStatusesJob>()).isEmpty()
    }

    @Test
    fun `selecting selling plans publishes a pull of every selling plan group`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "preorder"))
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(sellingPlanSettings())

        assertThat(jobPublisher.takePublishedJobs<ShopifyPullAllSellingPlanGroupsJob>().single().posLinkToken)
            .isEqualTo(posLinkToken())
    }

    @Test
    fun `changing settings while selling plans stay selected publishes no selling plan group pull`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(sellingPlanSettings())
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(
            sellingPlanSettings(
                PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.TAGS, preorderKeywords = listOf("preorder")),
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<ShopifyPullAllSellingPlanGroupsJob>()).isEmpty()
    }

    @Test
    fun `deselecting selling plans publishes no selling plan group pull`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(sellingPlanSettings())
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(syncAsPreorderSettings(keyword = "preorder"))

        assertThat(jobPublisher.takePublishedJobs<ShopifyPullAllSellingPlanGroupsJob>()).isEmpty()
    }

    @Test
    fun `saving unchanged selling plan settings publishes no selling plan group pull`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(sellingPlanSettings())
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(sellingPlanSettings())

        assertThat(jobPublisher.takePublishedJobs<ShopifyPullAllSellingPlanGroupsJob>()).isEmpty()
    }

    @Test
    fun `changing only the answer for selling-plan-only matches publishes no refresh and no selling plan group pull`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(sellingPlanSettings())
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(
            sellingPlanSettings(sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.FLAG_FOR_REVIEW),
        )

        assertThat(jobPublisher.takePublishedJobs<RefreshBrandPreorderStatusesJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<ShopifyPullAllSellingPlanGroupsJob>()).isEmpty()
        assertThat(brandLinkSettingsCRUDService.getBrandSettings(brandLinkId).preorderSyncSettings?.sellingPlanMatchHandling)
            .isEqualTo(PreorderSyncSettings.SellingPlanMatchHandling.FLAG_FOR_REVIEW)
    }

    @Test
    fun `changing a signal source together with the answer still publishes a preorder status refresh`() {
        jobPublisher.runJobs(false)
        updatePreorderSyncSettings(sellingPlanSettings())
        jobPublisher.clearAllJobs()

        updatePreorderSyncSettings(
            sellingPlanSettings(
                PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.TAGS, preorderKeywords = listOf("preorder")),
                sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.FLAG_FOR_REVIEW,
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<RefreshBrandPreorderStatusesJob>().single().brandLinkToken)
            .isEqualTo(brandLinkToken())
    }

    @Test
    fun `an update that omits preorder sync settings publishes no selling plan group pull`() {
        jobPublisher.runJobs(false)

        updatePreorderSyncSettings(null)

        assertThat(jobPublisher.takePublishedJobs<ShopifyPullAllSellingPlanGroupsJob>()).isEmpty()
    }

    private fun syncAsPreorderSettings(keyword: String): PreorderSyncSettings {
        return PreorderSyncSettings(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            preorderSignalSources = listOf(
                PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.TITLE, preorderKeywords = listOf(keyword)),
            ),
            missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.IMPORT_AS_DRAFT,
        )
    }

    private fun sellingPlanSettings(
        vararg otherSignalSources: PreorderSignalSourceProto,
        sellingPlanMatchHandling: PreorderSyncSettings.SellingPlanMatchHandling =
            PreorderSyncSettings.SellingPlanMatchHandling.CONVERT_TO_PREORDER,
    ): PreorderSyncSettings {
        return PreorderSyncSettings(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            preorderSignalSources = listOf(PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.PREORDER_APP)) +
                otherSignalSources,
            missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.IMPORT_AS_DRAFT,
            sellingPlanMatchHandling = sellingPlanMatchHandling,
        )
    }

    private fun brandLinkToken(): Token<RETAILER_POS_BRAND_LINK> {
        return transactor.callPrimaryReadOnly { session -> session.load(brandLinkId).token }
    }

    private fun posLinkToken(): Token<RETAILER_POS_LINK> {
        return transactor.callPrimaryReadOnly { session -> session.load(brandLinkId).pos_link.token }
    }

    private fun updatePreorderSyncSettings(
        newPreorderSyncSettings: PreorderSyncSettings?,
    ): RetailerPosBrandLinkSettings {
        val currentSettings = brandLinkSettingsCRUDService.getBrandSettings(brandLinkId)
        return brandLinkSettingsCRUDService.updateBrandSettings(
            newSettings = currentSettings.copy(preorderSyncSettings = newPreorderSyncSettings),
            brandLinkId = brandLinkId,
            pushAllPrices = false,
        )
    }
}
