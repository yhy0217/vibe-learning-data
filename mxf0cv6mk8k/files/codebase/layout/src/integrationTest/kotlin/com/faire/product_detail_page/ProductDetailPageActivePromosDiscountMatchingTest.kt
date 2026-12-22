package com.faire.product_detail_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TIER_ONE_MINIMUM_CENTS = 100_00L
private const val TIER_TWO_MINIMUM_CENTS = 200_00L

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductDetailPageActivePromosDiscountMatchingTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `matches discount and descriptions on every promo in activePromoCollections during Faire Market showtime`() {
        val startAt = clock.currentDateTime().minusHours(1)
        testSetupHelper.createPromotionalEvent(
            startAt = startAt,
            endAt = startAt.plusDays(3),
        )
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createMarketPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(TIER_ONE_MINIMUM_CENTS, USD),
                    discountBps = 5_00L,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(TIER_TWO_MINIMUM_CENTS, USD),
                    discountBps = 10_00L,
                ),
            ),
        )

        val response = retailerUser.getProductDetailPage(product.token)

        val promos = response.brand!!.activePromoCollections.single().promos
            .sortedBy { it.minimumCents }
        assertThat(promos).hasSize(2)
        with(promos[0]) {
            assertThat(discountBps).isEqualTo(10_00L)
            assertThat(shortDescription).isEqualTo("Up to 10% off")
            assertThat(longDescription).isEqualTo("Up to 10% off")
        }
        with(promos[1]) {
            assertThat(discountBps).isEqualTo(15_00L)
            assertThat(shortDescription).isEqualTo("Up to 15% off")
            assertThat(longDescription).isEqualTo("Up to 15% off")
        }
    }
}
