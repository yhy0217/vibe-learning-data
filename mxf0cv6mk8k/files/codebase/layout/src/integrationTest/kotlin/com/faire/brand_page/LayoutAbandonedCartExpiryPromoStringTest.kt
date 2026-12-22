package com.faire.brand_page

import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.crm.brand.createBrandPromoCollectionRetailerTarget
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

/**
 * The per-retailer abandoned-cart expiry: an `ABANDONED_CART_AUTOMATION` promo collection is open-ended, so the date
 * the retailer sees comes from the expiry stamped on their `brand_promo_collection_retailer_targets` row, read through
 * [LayoutAbandonedCartExpiryProvider] by the shared [BrandPromoStringCalculator].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutAbandonedCartExpiryPromoStringTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var brandPromoStringCalculator: BrandPromoStringCalculator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private val brandToken: Token<BRAND> by lazy {
        testSetupHelper.createBrand(name = "Candle City").token
    }

    @Test
    fun `open cart promo displays the per-retailer expiry`() {
        val retailerUserTester = createRetailerUserTester()
        val collectionToken = createAbandonedCartCollection()
        createTarget(collectionToken, retailerUserTester.token, expiresAt = clock.currentDateTime().plusDays(7))

        val promoDisplayTexts = getPromoDisplayTexts(retailerUserTester)

        assertThat(promoDisplayTexts).hasSize(1)
        // 7-day per-retailer window; the open-ended collection itself has no end date.
        assertThat(promoDisplayTexts.single().promoNote).isEqualTo("7 days left")
    }

    @Test
    fun `open cart promo shows each retailer its own expiry`() {
        val retailerA = createRetailerUserTester()
        val retailerB = createRetailerUserTester()
        val collectionToken = createAbandonedCartCollection()
        createTarget(collectionToken, retailerA.token, expiresAt = clock.currentDateTime().plusDays(7))
        createTarget(collectionToken, retailerB.token, expiresAt = clock.currentDateTime().plusDays(3))

        assertThat(getPromoDisplayTexts(retailerA).single().promoNote).isEqualTo("7 days left")
        assertThat(getPromoDisplayTexts(retailerB).single().promoNote).isEqualTo("3 days left")
    }

    @Test
    fun `open cart promo with no stamped expiry shows no time frame`() {
        val retailerUserTester = createRetailerUserTester()
        val collectionToken = createAbandonedCartCollection()
        // The row exists but carries no expiry.
        createTarget(collectionToken, retailerUserTester.token, expiresAt = null)

        val promoDisplayTexts = getPromoDisplayTexts(retailerUserTester)

        assertThat(promoDisplayTexts).hasSize(1)
        assertThat(promoDisplayTexts.single().promoNote).isNull()
    }

    @Test
    fun `open cart promo with no target row for the retailer shows no time frame`() {
        val retailerUserTester = createRetailerUserTester()
        val otherRetailer = createRetailerUserTester()
        val collectionToken = createAbandonedCartCollection()
        createTarget(collectionToken, otherRetailer.token, expiresAt = clock.currentDateTime().plusDays(7))

        val promoDisplayTexts = getPromoDisplayTexts(retailerUserTester)

        assertThat(promoDisplayTexts).hasSize(1)
        assertThat(promoDisplayTexts.single().promoNote).isNull()
    }

    @Test
    fun `open cart promo whose per-retailer expiry has passed keeps the promo and shows a negative countdown`() {
        val retailerUserTester = createRetailerUserTester()
        val collectionToken = createAbandonedCartCollection()
        createTarget(collectionToken, retailerUserTester.token, expiresAt = clock.currentDateTime().minusDays(1))

        val promoDisplayTexts = getPromoDisplayTexts(retailerUserTester)

        // The collection is ALL_RETAILERS, so the expired target does not hide it, and the shared calculator renders
        // the elapsed window as a negative countdown.
        assertThat(promoDisplayTexts).hasSize(1)
        assertThat(promoDisplayTexts.single().promoNote).isEqualTo("-1 day left")
    }

    private fun createRetailerUserTester(): RetailerUserTester {
        val retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.localeKey = LocaleKey.ENGLISH
        return retailerUserTester
    }

    private fun createAbandonedCartCollection(): Token<BRAND_PROMO_COLLECTION> {
        return testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            code = "OPENCART",
            program = BrandPromoCollection.Program.ABANDONED_CART_AUTOMATION,
            retailerAudience = BrandPromoCollection.RetailerAudience.ALL_RETAILERS,
            endAt = null,
            childPromos = listOf(testSetupHelper.createBrandPromo(discountBps = 10_00L)),
        ).token
    }

    private fun createTarget(
        collectionToken: Token<BRAND_PROMO_COLLECTION>,
        retailerToken: Token<RETAILER>,
        expiresAt: DateTime?,
    ) {
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collectionToken,
            retailerToken = retailerToken,
            expiresAt = expiresAt,
        )
    }

    private fun getPromoDisplayTexts(retailerUserTester: RetailerUserTester): List<PromoDisplayText> {
        return retailerUserTester.inSession {
            brandPromoStringCalculator.getPromoDisplayResultsForBrand(
                brand = Brand(token = brandToken.id, name = "Candle City"),
                retailer = Retailer(token = retailerUserTester.token.id, country = "USA"),
                faireFundedPromos = listOf(),
                hasInsiderFreeShipping = false,
            ).promoDisplayInfos.map { it.toPromoDisplayText() }
        }
    }
}
