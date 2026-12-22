package com.faire.brand_page

import com.faire.brand.BrandPageCondensedPromoBundle
import com.faire.brand.BrandPageFreeShippingData
import com.faire.brand.banner.BrandViewBannerInsiderPromoProducer
import com.faire.brand.header.BrandPageEvergreenFreeShippingDisplayInfoProducer
import com.faire.brand.header.EffectiveBrandMinimumProducer
import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.BrandPromoStringCalculator.BrandPromoDisplayResults
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS
import com.faire.product_detail_page.producers.LayoutRetailerToRetailerProducer
import com.faire.product_detail_page.producers.RetailerProducer
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val BRAND_MINIMUM_CENTS = 100_00L
private const val THRESHOLD_CENTS = 50_00L
private const val THRESHOLD_TEXT = "$50"
private const val MEMBERSHIP_VERSION = 4L
private const val MEMBERSHIP_PERIOD_DAYS = 30

/**
 * Pins that the shared brand page consumers of `Retailer.orderMinimumOverrides` give the same answer in Layout as in
 * the backend for an overridden brand, once Layout's `Retailer` comes from [LayoutBrandPageRetailerProducer].
 *
 * The three readers are `EffectiveBrandMinimumProducer`, `BrandViewBannerInsiderPromoProducer` and the insider
 * evergreen free-shipping minimum in `RealBrandPromoStringCalculator.computeBrandMinimum`, which reaches the header
 * through `BrandPageEvergreenFreeShippingDisplayInfoProducer`. Each is run twice for the overridden retailer: once on
 * the Layout `Retailer`, and once on a `Retailer` shaped the way `DbRetailer.toWire` shapes it in the backend (the same
 * proto, with `brandName` set), and the two must be equal. The expectations themselves come from the backend:
 *  - an overridden brand's effective minimum is zero, and an override that has expired gives the brand's own minimum
 *    back (`BrandMinimumsTest`, `order minimum override expires after a day`);
 *  - the insider label names a free-shipping threshold only when it is above the brand minimum
 *    (`RealCoreInsiderBrandLabelBuilder.hasThresholdGreaterThanBrandMinimum`), so with a $50 threshold under a $100
 *    brand minimum the threshold is hidden, and shown once the override takes the minimum to zero.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageOrderMinimumOverrideParityTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerProducer: RetailerProducer

    @Inject
    private lateinit var brandPageRetailerProducer: LayoutBrandPageRetailerProducer

    @Inject
    private lateinit var pdpRetailerProducer: LayoutRetailerToRetailerProducer

    @Inject
    private lateinit var brandPageBrandProducer: LayoutBrandPageBrandProducer

    @Inject
    private lateinit var effectiveBrandMinimumProducer: EffectiveBrandMinimumProducer

    @Inject
    private lateinit var insiderPromoProducer: BrandViewBannerInsiderPromoProducer

    @Inject
    private lateinit var evergreenFreeShippingProducer: BrandPageEvergreenFreeShippingDisplayInfoProducer

    @Inject
    private lateinit var brandPromoStringCalculator: BrandPromoStringCalculator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    private val brandToken: Token<BRAND> by lazy {
        testSetupHelper.createBrand(
            name = "Candle City",
            firstOrderMinimumAmountCents = BRAND_MINIMUM_CENTS,
            reorderMinimumAmountCents = BRAND_MINIMUM_CENTS,
        ).token
    }

    @Test
    fun `the effective brand minimum of an overridden brand is zero`() {
        val retailerUser = createInsiderRetailerUser()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val minimum = effectiveBrandMinimum(retailerUser)

        assertThat(minimum).isEqualTo(moneyOf(0L, USD))
    }

    @Test
    fun `the effective brand minimum without an override is the brand's own minimum`() {
        val retailerUser = createInsiderRetailerUser()

        val minimum = effectiveBrandMinimum(retailerUser)

        assertThat(minimum).isEqualTo(moneyOf(BRAND_MINIMUM_CENTS, USD))
    }

    @Test
    fun `the effective brand minimum is the brand's own again once the override has expired`() {
        val retailerUser = createInsiderRetailerUser()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)
        assertThat(effectiveBrandMinimum(retailerUser)).isEqualTo(moneyOf(0L, USD))

        clock.advance(settings.get(ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS).toLong() + 1L, TimeUnit.DAYS)

        assertThat(effectiveBrandMinimum(retailerUser)).isEqualTo(moneyOf(BRAND_MINIMUM_CENTS, USD))
    }

    @Test
    fun `an override on another brand leaves this brand's minimum alone`() {
        val retailerUser = createInsiderRetailerUser()
        val otherBrandToken = testSetupHelper.createBrand().token
        testSetupHelper.createOrderMinimumOverride(otherBrandToken, retailerUser.token)

        assertThat(effectiveBrandMinimum(retailerUser)).isEqualTo(moneyOf(BRAND_MINIMUM_CENTS, USD))
    }

    @Test
    fun `the effective brand minimum matches the backend shaped retailer`() {
        val retailerUser = createInsiderRetailerUser()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val layoutResult = effectiveBrandMinimum(retailerUser)
        val backendResult = effectiveBrandMinimum(retailerUser, retailer = backendShaped(retailerUser))

        assertThat(layoutResult).isEqualTo(backendResult)
    }

    @Test
    fun `the PDP retailer would have given the overridden brand a non-zero minimum, so the brand page needs its own`() {
        val retailerUser = createInsiderRetailerUser()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val pdpRetailer = retailerUser.inSession {
            pdpRetailerProducer.produces(retailerProducer.produces(sessionDataFor(retailerUser)))
        }

        assertThat(effectiveBrandMinimum(retailerUser, retailer = pdpRetailer))
            .isEqualTo(moneyOf(BRAND_MINIMUM_CENTS, USD))
    }

    @Test
    fun `the insider promo hides the threshold under the brand minimum when there is no override`() {
        val retailerUser = createInsiderRetailerUser()

        val promo = insiderPromo(retailerUser)

        assertThat(promo).isNotNull()
        assertThat(promo!!.title).doesNotContain(THRESHOLD_TEXT)
    }

    @Test
    fun `the insider promo shows the threshold once the brand is overridden, as the backend does`() {
        val retailerUser = createInsiderRetailerUser()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val layoutPromo = insiderPromo(retailerUser)
        val backendPromo = insiderPromo(retailerUser, retailer = backendShaped(retailerUser))

        assertThat(layoutPromo).isNotNull()
        assertThat(layoutPromo!!.title).contains(THRESHOLD_TEXT)
        assertThat(layoutPromo).isEqualTo(backendPromo)
    }

    @Test
    fun `the insider evergreen free shipping hides the threshold under the brand minimum when there is no override`() {
        val retailerUser = createInsiderRetailerUser()

        val evergreen = calculatorEvergreen(retailerUser)

        assertThat(evergreen).isNotNull()
        assertThat(evergreen!!.title).doesNotContain(THRESHOLD_TEXT)
    }

    @Test
    fun `the insider evergreen free shipping shows the threshold once the brand is overridden, as the backend does`() {
        val retailerUser = createInsiderRetailerUser()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val layoutEvergreen = calculatorEvergreen(retailerUser)
        val backendEvergreen = calculatorEvergreen(retailerUser, retailer = backendShaped(retailerUser))

        assertThat(layoutEvergreen).isNotNull()
        assertThat(layoutEvergreen!!.title).contains(THRESHOLD_TEXT)
        assertThat(layoutEvergreen).isEqualTo(backendEvergreen)
    }

    @Test
    fun `the header's evergreen free shipping producer shows the threshold once the brand is overridden`() {
        val retailerUser = createInsiderRetailerUser()
        val withoutOverride = headerEvergreen(retailerUser)
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val layoutEvergreen = headerEvergreen(retailerUser)
        val backendEvergreen = headerEvergreen(retailerUser, retailer = backendShaped(retailerUser))

        assertThat(withoutOverride!!.title).doesNotContain(THRESHOLD_TEXT)
        assertThat(layoutEvergreen!!.title).contains(THRESHOLD_TEXT)
        assertThat(layoutEvergreen).isEqualTo(backendEvergreen)
    }

    private fun createInsiderRetailerUser(): RetailerUserTester {
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.localeKey = LocaleKey.ENGLISH
        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(
                latestMembership = Membership(
                    token = Token.generate<MEMBERSHIP>().id,
                    type = Membership.Type.SELECT,
                    state = Membership.State.ACTIVE,
                    active = true,
                    membershipVersion = MEMBERSHIP_VERSION,
                    createdAt = clock.currentTimeMillis(),
                    currentPeriodStartAt = clock.currentTimeMillis(),
                    currentPeriodEndAt = clock.currentDateTime().plusDays(MEMBERSHIP_PERIOD_DAYS).millis,
                ),
            )
        }
        return retailerUser
    }

    private fun sessionDataFor(retailerUser: RetailerUserTester): SessionData {
        return FakeRetailerSessionData(retailerToken = retailerUser.token)
    }

    private fun layoutRetailer(retailerUser: RetailerUserTester): Retailer {
        return retailerUser.inSession {
            brandPageRetailerProducer.produces(retailerProducer.produces(sessionDataFor(retailerUser)))
        }!!
    }

    private fun backendShaped(retailerUser: RetailerUserTester): Retailer {
        val retailer = layoutRetailer(retailerUser)
        return retailer.copy(
            orderMinimumOverrides = retailer.orderMinimumOverrides.map {
                it.copy(brandName = "Candle City")
            },
        )
    }

    private fun brand(retailerUser: RetailerUserTester): Brand {
        return retailerUser.inSession {
            brandPageBrandProducer.produces(brandToken, sessionDataFor(retailerUser))
        }
    }

    private fun effectiveBrandMinimum(
        retailerUser: RetailerUserTester,
        retailer: Retailer? = layoutRetailer(retailerUser),
    ): FaireMoney {
        val brand = brand(retailerUser)
        return retailerUser.inSession {
            effectiveBrandMinimumProducer.produce(brand = brand, retailer = retailer)
        }
    }

    private fun insiderPromo(
        retailerUser: RetailerUserTester,
        retailer: Retailer? = layoutRetailer(retailerUser),
    ): PromoDisplayInfo? {
        val brand = brand(retailerUser)
        return retailerUser.inSession {
            insiderPromoProducer.produce(
                sessionData = sessionDataFor(retailerUser),
                retailer = retailer,
                brand = brand,
                applicableMembershipBenefits = thresholdBenefits(),
                promoBundle = BrandPageCondensedPromoBundle(
                    condensedResults = BrandPromoDisplayResults(
                        promoDisplayInfos = listOf(),
                        evergreenFreeShippingDisplayInfo = null,
                    ),
                    guaranteedFreeShippingBanner = null,
                ),
                brandPromos = listOf(),
                shouldShowDdpWhitelistedInfo = false,
                isFbfBenefitsRetailer = false,
            )
        }
    }

    private fun calculatorEvergreen(
        retailerUser: RetailerUserTester,
        retailer: Retailer? = layoutRetailer(retailerUser),
    ): PromoDisplayInfo? {
        val brand = brand(retailerUser)
        return retailerUser.inSession {
            brandPromoStringCalculator.getCondensedBrandPromoDisplayResultsForBrand(
                brand = brand,
                retailer = retailer,
                faireFundedPromos = listOf(),
                hasInsiderFreeShipping = true,
                applicableMembershipBenefits = thresholdBenefits(),
            ).evergreenFreeShippingDisplayInfo
        }
    }

    private fun headerEvergreen(
        retailerUser: RetailerUserTester,
        retailer: Retailer? = layoutRetailer(retailerUser),
    ): PromoDisplayInfo? {
        val brand = brand(retailerUser)
        return retailerUser.inSession {
            evergreenFreeShippingProducer.produce(
                brand = brand,
                retailer = retailer,
                freeShippingData = BrandPageFreeShippingData(
                    hasFaireDirect = false,
                    appendFreeShippingThresholdToMessage = false,
                    freeShippingInfo = null,
                ),
                faireFundedPromos = listOf(),
                applicableMembershipBenefits = thresholdBenefits(),
            )
        }
    }

    /**
     * The discount benefit is only there to get past `BRAND_PAGE_HEADER_OPTIMIZATION_XP_260310`, which is on in tests and
     * makes the insider promo producer drop a retailer whose benefits are only free shipping. It plays no part in the
     * threshold.
     */
    private fun thresholdBenefits(): ApplicableMembershipBenefits {
        return ApplicableMembershipBenefits(
            benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_DISCOUNT_BPS),
            minimumOrderAmount = moneyOf(THRESHOLD_CENTS, USD),
        )
    }
}
