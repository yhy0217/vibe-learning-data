package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.faire.brand.ShopifyBannerDismissalQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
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
import java.time.Instant
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class DismissShopifySalesChannelBannerActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `creates new DbShopifyBannerInfo when none exist`() {
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.IMPORT_PRODUCTS_BRAND_PORTAL)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.IMPORT_PRODUCTS_SALES_CHANNEL)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_BRAND_PORTAL)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_SALES_CHANNEL)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.VARIANT_IMPORT_RELEASE)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.PERFORMANCE_SIGNAL_SETTING_DEFAULT_ON)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.SHOPIFY_V2_MIGRATION_LANDING_PAGE)
        createsNewDbShopifyBannerInfo(ShopifySalesChannelBannerType.INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL)
    }

    @Test
    fun `update DbShopifyBannerInfo on dismissal for IMPORT_PRODUCTS`() {
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.IMPORT_PRODUCTS_BRAND_PORTAL)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.IMPORT_PRODUCTS_SALES_CHANNEL)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_BRAND_PORTAL)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_SALES_CHANNEL)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.VARIANT_IMPORT_RELEASE)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.PERFORMANCE_SIGNAL_SETTING_DEFAULT_ON)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.SHOPIFY_V2_MIGRATION_LANDING_PAGE)
        updateDbShopifyBannerInfo(ShopifySalesChannelBannerType.INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL)
    }

    @Test
    fun `update DbShopifyBannerInfo on multiple dismissals for IMPORT_PRODUCTS`() {
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.IMPORT_PRODUCTS_BRAND_PORTAL)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.IMPORT_PRODUCTS_SALES_CHANNEL)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_BRAND_PORTAL)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_SALES_CHANNEL)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.UPDATE_TO_ENABLE_PRODUCT_AUTO_SYNC)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.VARIANT_IMPORT_RELEASE)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.PERFORMANCE_SIGNAL_SETTING_DEFAULT_ON)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.SHOPIFY_V2_MIGRATION_LANDING_PAGE)
        updateDbShopifyBannerInfoOnMultipleDismissals(ShopifySalesChannelBannerType.INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL)
    }

    @Test
    fun `should throw bad request when missing dismissedAt`() {
        assertThatThrownBy {
            brandsPosTester.dismissShopifySalesChannelBanner(
                dismissedAt = null,
                bannerType = ShopifySalesChannelBannerType.IMPORT_PRODUCTS_SALES_CHANNEL,
            )
        }.hasMessage("The request must contain a dismissedAt timestamp")
    }

    @Test
    fun `should throw bad request when missing bannerType`() {
        assertThatThrownBy {
            brandsPosTester.dismissShopifySalesChannelBanner(clock.currentTimeMillis(), null)
        }.hasMessage("The request must contain a bannerType")
    }

    private fun createsNewDbShopifyBannerInfo(bannerType: ShopifySalesChannelBannerType) {
        dismissBannerAndAssertThatDismissedAtIsNow(bannerType)
    }

    private fun updateDbShopifyBannerInfo(bannerType: ShopifySalesChannelBannerType) {
        dismissBannerAndAssertThatDismissedAtIsNow(bannerType)

        clock.advance(2, TimeUnit.DAYS)
        dismissBannerAndAssertThatDismissedAtIsNow(bannerType)
    }

    private fun updateDbShopifyBannerInfoOnMultipleDismissals(bannerType: ShopifySalesChannelBannerType) {
        dismissBannerAndAssertThatDismissedAtIsNow(bannerType)
        clock.advance(1, TimeUnit.DAYS)

        dismissBannerAndAssertThatDismissedAtIsNow(bannerType)
        clock.advance(1, TimeUnit.DAYS)

        dismissBannerAndAssertThatDismissedAtIsNow(bannerType)
        clock.advance(1, TimeUnit.DAYS)

        dismissBannerAndAssertThatDismissedAtIsNow(bannerType)
    }

    private fun dismissBannerAndAssertThatDismissedAtIsNow(bannerType: ShopifySalesChannelBannerType) {
        val now = clock.currentInstant()
        brandsPosTester.dismissShopifySalesChannelBanner(now.toEpochMilli(), bannerType)
        assertThatImportBannerDismissedAtIs(now, bannerType)
    }

    private fun assertThatImportBannerDismissedAtIs(dismissedAt: Instant, bannerType: ShopifySalesChannelBannerType) {
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            val dbBannerInfo = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
                session = session,
                brandLinkId = dbBrandLink.id,
                bannerType = bannerType,
            )!!
            assertThat(dbBannerInfo.dismissedAt).isEqualTo(dismissedAt)
        }
    }
}
