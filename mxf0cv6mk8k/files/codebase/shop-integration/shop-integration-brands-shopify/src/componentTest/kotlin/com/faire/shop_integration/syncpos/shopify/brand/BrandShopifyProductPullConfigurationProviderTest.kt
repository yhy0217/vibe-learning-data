package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_VARIANT_PRICE_FOR_SHOP_CURRENCY_260921
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.catalog.DbPriceConversionSetting.Companion.DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncSettingsPersistor
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val NON_SOURCE_OF_TRUTH_PRICE_PERCENTAGE = 200L

private val SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class BrandShopifyProductPullConfigurationProviderTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var pullConfigurationProvider: BrandShopifyProductPullConfigurationProvider

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var preorderSyncSettingsPersistor: PreorderSyncSettingsPersistor

    @Inject
    private lateinit var clock: TestClock

    private val brandToken: Token<BRAND> = Token.generate()

    @BeforeEach
    fun setUp() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
    }

    @Test
    fun `compare at price is used when the brand link keeps retail price as the source of truth`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)

        assertThat(pullConfigurationProvider.useCompareAtPriceIfMeetsCriteria(getPosLinkId())).isTrue()
    }

    @Test
    fun `compare at price is not used when the brand link converts retail price`() {
        createBrandLink(retailPricePercentage = NON_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)

        assertThat(pullConfigurationProvider.useCompareAtPriceIfMeetsCriteria(getPosLinkId())).isFalse()
    }

    @Test
    fun `compare at price is not used when the pos link has no active brand link`() {
        assertThat(pullConfigurationProvider.useCompareAtPriceIfMeetsCriteria(getPosLinkId())).isFalse()
    }

    @Test
    fun `variant price is used for the shop currency when the brand is enabled`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)

        assertThat(pullConfigurationProvider.useVariantPriceForShopCurrency(getPosLinkId())).isTrue()
    }

    @Test
    fun `variant price is not used for the shop currency when the brand is disabled`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_VARIANT_PRICE_FOR_SHOP_CURRENCY_260921, false)

        assertThat(pullConfigurationProvider.useVariantPriceForShopCurrency(getPosLinkId())).isFalse()
    }

    @Test
    fun `variant price is not used for the shop currency when the pos link has no active brand link`() {
        assertThat(pullConfigurationProvider.useVariantPriceForShopCurrency(getPosLinkId())).isFalse()
    }

    @Test
    fun `preorder sync with selling plans is selected when the brand syncs preorders as preorders with the preorder app selected`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        savePreorderSignalSources(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            PreorderSignalSource.Source.PREORDER_APP,
        )

        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isTrue()
    }

    @Test
    fun `preorder sync with selling plans is not selected when preorders sync as available to ship with the preorder app selected`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        savePreorderSignalSources(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
            PreorderSignalSource.Source.PREORDER_APP,
        )

        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isFalse()
    }

    @Test
    fun `preorder sync with selling plans is not selected when the toggle is off even with the preorder app selected`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        savePreorderSignalSources(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            PreorderSignalSource.Source.PREORDER_APP,
        )
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isFalse()
    }

    @Test
    fun `preorder sync with selling plans is not selected when the preorder app is not selected`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        savePreorderSignalSources(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            PreorderSignalSource.Source.TAGS,
        )

        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isFalse()
    }

    @Test
    fun `preorder sync with selling plans is not selected after the preorder app is removed from the saved sources`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        savePreorderSignalSources(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            PreorderSignalSource.Source.PREORDER_APP,
        )
        savePreorderSignalSources(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
            PreorderSignalSource.Source.TAGS,
        )

        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isFalse()
    }

    @Test
    fun `preorder sync with selling plans is not selected when the brand has no preorder sync settings`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)

        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isFalse()
    }

    @Test
    fun `preorder sync with selling plans is not selected while the brand link is still linking without preorder sync settings`() {
        createBrandLink(
            retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE,
            brandLinkState = BrandLinkState.LINKING,
        )

        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isFalse()
    }

    @Test
    fun `the link is linking with selling plan sync enabled while the brand link is still linking`() {
        createBrandLink(
            retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE,
            brandLinkState = BrandLinkState.LINKING,
        )

        assertThat(pullConfigurationProvider.isLinkingWithSellingPlanSyncEnabled(getPosLinkId())).isTrue()
    }

    @Test
    fun `the link is not linking with selling plan sync enabled while the brand link is still linking when the toggle is off`() {
        createBrandLink(
            retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE,
            brandLinkState = BrandLinkState.LINKING,
        )
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        assertThat(pullConfigurationProvider.isLinkingWithSellingPlanSyncEnabled(getPosLinkId())).isFalse()
    }

    @Test
    fun `the link is not linking with selling plan sync enabled once the brand link is linked`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)

        assertThat(pullConfigurationProvider.isLinkingWithSellingPlanSyncEnabled(getPosLinkId())).isFalse()
    }

    @Test
    fun `preorder sync with selling plans is not selected when the pos link has no active brand link`() {
        assertThat(pullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(getPosLinkId())).isFalse()
    }

    @Test
    fun `an active link with selling plan sync enabled is found when the toggle is on without preorder sync settings`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)

        assertThat(pullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(getPosLinkId())).isTrue()
    }

    @Test
    fun `no active link with selling plan sync enabled is found when the toggle is off`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        assertThat(pullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(getPosLinkId())).isFalse()
    }

    @Test
    fun `no active link with selling plan sync enabled is found when the pos link has no active brand link`() {
        assertThat(pullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(getPosLinkId())).isFalse()
    }

    @Test
    fun `template suffix syncs when the toggle is on`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)

        assertThat(pullConfigurationProvider.shouldSyncTemplateSuffix(getPosLinkId())).isTrue()
    }

    @Test
    fun `template suffix syncs when preorders sync as available to ship without the theme template selected`() {
        createBrandLink(retailPricePercentage = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE)
        savePreorderSignalSources(
            preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
            PreorderSignalSource.Source.TAGS,
        )

        assertThat(pullConfigurationProvider.shouldSyncTemplateSuffix(getPosLinkId())).isTrue()
    }

    @Test
    fun `template suffix does not sync when the pos link has no active brand link`() {
        assertThat(pullConfigurationProvider.shouldSyncTemplateSuffix(getPosLinkId())).isFalse()
    }

    private fun savePreorderSignalSources(
        preorderProductSyncMode: PreorderSyncSettings.PreorderProductSyncMode,
        vararg sources: PreorderSignalSource.Source,
    ) {
        val posLinkId = getPosLinkId()
        transactor.callPrimary { session ->
            preorderSyncSettingsPersistor.save(
                session = session,
                dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!,
                newPreorderSyncSettings = PreorderSyncSettings(
                    preorderProductSyncMode = preorderProductSyncMode,
                    preorderSignalSources = sources.map { source -> PreorderSignalSource(source = source) },
                ),
            )
        }
    }

    private fun createBrandLink(
        retailPricePercentage: Long,
        brandLinkState: BrandLinkState = BrandLinkState.LINKED,
    ) {
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                SHOPIFY_STORE_ID,
            )!!
            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            if (brandLinkState == BrandLinkState.LINKED) {
                dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())
                dbBrandLink.moveToLinkedState()
            }
            dbBrandLink.price_conversion_settings.retail_price_percentage = retailPricePercentage
            session.save(dbBrandLink)
        }
    }

    private fun getPosLinkId(): Id<DbPosLink> {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, SHOPIFY_STORE_ID)!!.id
        }
    }
}
