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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class CheckShopifyBannerDismissalActionTest {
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
    fun `returns true when banner is dismissed`() {
        val bannerType = ShopifySalesChannelBannerType.IMPORT_PRODUCTS_BRAND_PORTAL
        val now = clock.currentDateTime()

        // Dismiss the banner
        brandsPosTester.dismissShopifySalesChannelBanner(now.millis, bannerType)

        // Check dismissal status
        val response = brandsPosTester.checkShopifyBannerDismissal(bannerType)

        assertThat(response.isDismissed).isTrue()
    }

    @Test
    fun `returns false when no banner record exists`() {
        val bannerType = ShopifySalesChannelBannerType.IMPORT_PRODUCTS_BRAND_PORTAL

        // Check dismissal status without creating any banner record
        val response = brandsPosTester.checkShopifyBannerDismissal(bannerType)

        assertThat(response.isDismissed).isFalse()
    }

    @Test
    fun `returns correct status for multiple banner types`() {
        val dismissedType = ShopifySalesChannelBannerType.IMPORT_PRODUCTS_BRAND_PORTAL
        val notDismissedType = ShopifySalesChannelBannerType.SUCCESSFUL_INSTALLATION
        val now = clock.currentDateTime()

        // Dismiss one banner
        brandsPosTester.dismissShopifySalesChannelBanner(now.millis, dismissedType)

        // Check both banners (one dismissed, one never created so not dismissed)
        val dismissedResponse = brandsPosTester.checkShopifyBannerDismissal(dismissedType)
        val notDismissedResponse = brandsPosTester.checkShopifyBannerDismissal(notDismissedType)

        assertThat(dismissedResponse.isDismissed).isTrue()
        assertThat(notDismissedResponse.isDismissed).isFalse()
    }

    @Test
    fun `returns false after banner is undismissed`() {
        val bannerType = ShopifySalesChannelBannerType.IMPORT_PRODUCTS_BRAND_PORTAL
        val now = clock.currentDateTime()

        // Dismiss the banner
        brandsPosTester.dismissShopifySalesChannelBanner(now.millis, bannerType)

        // Verify it's dismissed
        val dismissedResponse = brandsPosTester.checkShopifyBannerDismissal(bannerType)
        assertThat(dismissedResponse.isDismissed).isTrue()

        // Undismiss the banner
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            val banner = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
                session = session,
                brandLinkId = dbBrandLink.id,
                bannerType = bannerType,
            )!!
            banner.dismissedAt = null
            session.update(banner)
        }

        // Check dismissal status again
        val undismissedResponse = brandsPosTester.checkShopifyBannerDismissal(bannerType)
        assertThat(undismissedResponse.isDismissed).isFalse()
    }
}
