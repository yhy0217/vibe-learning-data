package com.faire.brand_page

import com.faire.brand.banner.BrandViewBannerVolumePricingProducer
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.orders.events.BrandSpecificCreditEvent
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction.VolumePricingMetaData
import com.faire.proto.data.PromoDisplayText.PromoType.VOLUME_PRICING
import com.faire.proto.data.Retailer
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.relationship_statistics.VolumePricingCreditsDynamoProvider
import com.faire.relationship_statistics.VolumePricingCreditsDynamoProvider.VolumePricingCreditsKey
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NOW = DateTime(2026, 6, 23, 12, 0, DateTimeZone.UTC)
private val PROGRAM_END_DATE = DateTime(2026, 7, 3, 12, 0, DateTimeZone.UTC)
private val SOONEST_CREDIT_EXPIRY = DateTime(2026, 7, 22, 12, 0, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageVolumePricingProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: BrandViewBannerVolumePricingProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var volumePricingCreditsDynamoProvider: VolumePricingCreditsDynamoProvider

    @Inject
    private lateinit var sessionDataProvider: SessionDataProvider

    private lateinit var retailerUser: RetailerUserTester
    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id, name = "Test Brand")

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207, true)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, true)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRAM_END_DATE, PROGRAM_END_DATE)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `shows the tier discount, the original credit from Dynamo and the soonest expiring remaining credit`() {
        givenTier(VolumeBasedDiscountTierEnum.SILVER)
        givenOriginalCredit(amountMinor = 1_000_00)
        val soonest = givenCredit(amountMinor = 400_00, expiresAt = SOONEST_CREDIT_EXPIRY)
        redeem(soonest.token, amountMinor = 150_50)
        givenCredit(amountMinor = 900_00, expiresAt = SOONEST_CREDIT_EXPIRY.plusDays(30))

        val card = produce()!!

        assertThat(card.type).isEqualTo(VOLUME_PRICING)
        assertThat(card.title).isEqualTo("5% off with volume pricing")
        assertThat(card.note).isEqualTo("10 days left")
        with(card.metaData()) {
            assertThat(title).isEqualTo("Volume pricing is ending on Jul 3, 2026")
            assertThat(description).isEqualTo(
                "You'll have through the end of the year to take advantage of your 5% discount, plus we've " +
                    "added \$1,000 in credits with Test Brand, auto-applied at checkout.",
            )
            assertThat(volumePricingTitle).isEqualTo("Volume pricing: 5% off")
            assertThat(volumePricingDescription).isEqualTo("Expires: Jul 3, 2026")
            assertThat(creditTitle).isEqualTo("Available credits: \$249.50")
            assertThat(creditDescription).isEqualTo("Expires: Jul 22, 2026")
        }
    }

    @Test
    fun `ignores expired and non volume pricing credits when picking the remaining credit`() {
        givenTier(VolumeBasedDiscountTierEnum.SILVER)
        givenOriginalCredit(amountMinor = 1_000_00)
        givenCredit(amountMinor = 999_00, expiresAt = NOW.minusDays(1))
        givenCredit(amountMinor = 888_00, expiresAt = NOW.plusDays(1), type = BrandSpecificCreditType.EXCLUSIVITY)
        givenCredit(amountMinor = 300_00, expiresAt = SOONEST_CREDIT_EXPIRY)

        with(produce()!!.metaData()) {
            assertThat(creditTitle).isEqualTo("Available credits: \$300")
            assertThat(creditDescription).isEqualTo("Expires: Jul 22, 2026")
        }
    }

    @Test
    fun `falls back to a zero balance expiring today when the original credit has no remaining credit row`() {
        givenTier(VolumeBasedDiscountTierEnum.SILVER)
        givenOriginalCredit(amountMinor = 1_000_00)

        with(produce()!!.metaData()) {
            assertThat(creditTitle).isEqualTo("Available credits: \$0")
            assertThat(creditDescription).isEqualTo("Expires: Jun 23, 2026")
        }
    }

    @Test
    fun `shows the discount only rollback text when there is no original credit, whatever credits are replicated`() {
        givenTier(VolumeBasedDiscountTierEnum.SILVER)
        givenCredit(amountMinor = 400_00, expiresAt = SOONEST_CREDIT_EXPIRY)

        val card = produce()!!

        assertThat(card.title).isEqualTo("5% off with volume pricing")
        with(card.metaData()) {
            assertThat(description)
                .isEqualTo("You'll have through the end of the year to take advantage of your 5% discount.")
            assertThat(creditTitle).isNull()
            assertThat(creditDescription).isNull()
        }
    }

    @Test
    fun `does not read the original credit of another retailer`() {
        givenTier(VolumeBasedDiscountTierEnum.SILVER)
        givenOriginalCredit(amountMinor = 1_000_00, forRetailer = Token.generate())

        with(produce()!!.metaData()) {
            assertThat(creditTitle).isNull()
        }
    }

    @Test
    fun `leads with the credit when the retailer has no tier but has an original credit`() {
        givenOriginalCredit(amountMinor = 1_000_00)
        givenCredit(amountMinor = 1_000_00, expiresAt = SOONEST_CREDIT_EXPIRY)
        givenYearVolume(minor = 1_000_00)

        val card = produce()!!

        assertThat(card.title).isEqualTo("\$1,000 in volume pricing credits")
        assertThat(card.note).isNull()
        with(card.metaData()) {
            assertThat(volumePricingTitle).isNull()
            assertThat(creditTitle).isEqualTo("Available credits: \$1,000")
            assertThat(creditDescription).isEqualTo("Expires: Jul 22, 2026")
        }
    }

    @Test
    fun `shows nothing when the retailer has no tier and no original credit`() {
        givenYearVolume(minor = 1_000_00)
        givenCredit(amountMinor = 400_00, expiresAt = SOONEST_CREDIT_EXPIRY)

        assertThat(produce()).isNull()
    }

    @Test
    fun `does not read the original credit or the remaining credit while progress tracking is enabled`() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, false)
        givenTier(VolumeBasedDiscountTierEnum.SILVER)
        givenOriginalCredit(amountMinor = 1_000_00)
        givenCredit(amountMinor = 400_00, expiresAt = SOONEST_CREDIT_EXPIRY)

        val card = produce()!!

        assertThat(card.title).isEqualTo("5% off with volume pricing")
        assertThat(card.note).isNull()
        with(card.metaData()) {
            assertThat(creditTitle).isNull()
            assertThat(creditDescription).isNull()
            assertThat(title).isNull()
            assertThat(progressData!!.effectiveVolumePricingTier).isNotNull()
        }
    }

    @Test
    fun `shows nothing for a retailer without a volume pricing relationship while progress tracking is enabled`() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, false)
        givenOriginalCredit(amountMinor = 1_000_00)
        givenYearVolume(minor = 1_000_00)

        assertThat(produce()).isNull()
    }

    @Test
    fun `shows nothing when volume pricing is disabled for the retailer`() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, true)
        givenTier(VolumeBasedDiscountTierEnum.SILVER)
        givenOriginalCredit(amountMinor = 1_000_00)

        assertThat(produce()).isNull()
    }

    private fun produce(): PromoDisplayInfo? {
        return retailerUser.inSession {
            producer.produce(
                brand = brand,
                retailer = Retailer(token = retailerUser.token.id),
                sessionData = sessionDataProvider.getOrThrow(),
            )
        }
    }

    private fun PromoDisplayInfo.metaData(): VolumePricingMetaData {
        return toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.volumePricingMetaData!!
    }

    private fun givenTier(tier: VolumeBasedDiscountTierEnum) {
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            year = NOW.year,
            tier = tier,
        )
        givenYearVolume(minor = 8_000_00)
    }

    private fun givenYearVolume(minor: Long) {
        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            year = NOW.year,
            retailerGrossItemsMinor = minor,
        )
    }

    private fun givenOriginalCredit(
        amountMinor: Long,
        forRetailer: Token<RETAILER> = retailerUser.token,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = volumePricingCreditsDynamoProvider,
            keyToValue = mapOf(VolumePricingCreditsKey(forRetailer, brandToken) to amountMinor),
            reset = false,
        )
    }

    private fun givenCredit(
        amountMinor: Long,
        expiresAt: DateTime,
        type: BrandSpecificCreditType = BrandSpecificCreditType.VOLUME_PRICING,
    ): BrandSpecificCreditEvent = testSetupHelper.createBrandSpecificCredit(
        retailerToken = retailerUser.token,
        brandToken = brandToken,
        type = type,
        amountMinor = amountMinor,
        retailerCurrency = USD,
        expiresAt = expiresAt,
    )

    private fun redeem(creditToken: Token<BRAND_SPECIFIC_CREDIT>, amountMinor: Long) {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            retailerCurrency = USD,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.BRAND_SPECIFIC_CREDIT,
                    retailerAmount = moneyOf(amountMinor, USD),
                    appliedBrandSpecificCreditToken = creditToken,
                ),
            ),
        )
    }
}
