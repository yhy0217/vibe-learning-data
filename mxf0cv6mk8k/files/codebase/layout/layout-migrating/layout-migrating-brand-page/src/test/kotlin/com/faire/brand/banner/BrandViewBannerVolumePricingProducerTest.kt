package com.faire.brand.banner

import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.brand.seams.BrandPageRemainingCreditBalance
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PromoDisplayText.PromoType.VOLUME_PRICING
import com.faire.proto.data.Retailer
import com.faire.proto.data.VolumePricingProgressData
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.BrandVolumeDiscountInfo
import com.faire.relationship_statistics.CoreVolumePricingStringGenerator
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum.NONE
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum.SILVER
import com.faire.relationship_statistics.VolumePricingCreditsDynamoProvider
import com.faire.relationship_statistics.toProto
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CURRENT_YEAR_TITLE = "2026 volume pricing: 5% off"
private const val CURRENT_YEAR_DESCRIPTION = "Based on 2026 spend of $8,000"
private const val NEXT_YEAR_TITLE = "2027 volume pricing: 5%"
private const val NEXT_YEAR_DESCRIPTION = "Based on 2026 spend of $8,000"
private const val NEXT_YEAR_PROGRESS = "$2,000 away from 8% off"
private const val COMBINED_TITLE = "2026 & 2027 volume pricing: 5%"
private const val FORMATTED_PROGRAM_END_DATE = "Dec 31, 2026"
private const val FORMATTED_CREDIT_EXPIRY = "Sep 30, 2026"

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerVolumePricingProducerTest {
    private val now = DateTime(2026, 6, 23, 0, 0, DateTimeZone.UTC)
    private val programEndDate = DateTime(2026, 7, 3, 0, 0, DateTimeZone.UTC)
    private val creditExpiry = DateTime(2026, 9, 30, 0, 0, DateTimeZone.UTC)

    private val clock = TestClock(now)
    private val settings: Settings = mockk()
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService = mockk()
    private val volumePricingCreditsDynamoProvider: VolumePricingCreditsDynamoProvider = mockk()
    private val brandSpecificCreditBalanceFetcher: BrandPageBrandSpecificCreditBalanceFetcher = mockk()
    private val volumePricingStringGenerator: CoreVolumePricingStringGenerator = mockk()
    private val moneyFormatter: MoneyFormatter = mockk()
    private val dateFormatter: DateFormatter = mockk()

    private val producer = BrandViewBannerVolumePricingProducer(
        clock = clock,
        stringTranslator = FakeEnglishStringTranslator(),
        settings = settings,
        volumeBasedDiscountService = volumeBasedDiscountService,
        volumePricingCreditsDynamoProvider = volumePricingCreditsDynamoProvider,
        brandSpecificCreditBalanceFetcher = brandSpecificCreditBalanceFetcher,
        volumePricingStringGenerator = volumePricingStringGenerator,
        moneyFormatter = moneyFormatter,
        dateFormatter = dateFormatter,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id)
    private val brand = Brand(token = brandToken.id, name = "Test Brand")
    private val retailerSessionData = FakeRetailerSessionData(retailerToken)

    @BeforeEach
    fun setUp() {
        givenSetting(CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207, true)
        givenSetting(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        every { settings.get(CoreBrandOrderSetting.VOLUME_PRICING_PROGRAM_END_DATE) } returns programEndDate
        every {
            moneyFormatter.format(eq(moneyOf(1_000_00, USD)), any(), eq(MoneyFormatter.ShowCents.NEVER))
        } returns "$1,000"
        every {
            moneyFormatter.format(eq(moneyOf(250_50, USD)), any(), eq(MoneyFormatter.ShowCents.NONZERO))
        } returns "$250.50"
        every {
            moneyFormatter.format(eq(moneyOf(1_000_00, USD)), any(), eq(MoneyFormatter.ShowCents.NONZERO))
        } returns "$1,000.00"
        every { dateFormatter.format(eq(programEndDate), any<FaireDateFormat>()) } returns FORMATTED_PROGRAM_END_DATE
        every { dateFormatter.format(eq(creditExpiry), any<FaireDateFormat>()) } returns FORMATTED_CREDIT_EXPIRY
        every { dateFormatter.format(eq(now), any<FaireDateFormat>()) } returns "Jun 23, 2026"
    }

    @Test
    fun `returns null when retailer is null`() {
        assertThat(producer.produce(brand = brand, retailer = null, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when session has no retailer`() {
        assertThat(
            producer.produce(brand = brand, retailer = retailer, sessionData = FakeLoggedOutSessionData),
        ).isNull()
    }

    @Test
    fun `returns null when volume based discounts setting is disabled`() {
        givenSetting(CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207, false)

        assertThat(producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when volume pricing disabled setting is on`() {
        givenSetting(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, true)

        assertThat(producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when there is no brand volume discount info`() {
        every { volumeBasedDiscountService.getBrandVolumeDiscountInfo(retailerToken, brandToken) } returns null

        assertThat(producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when effective tier is NONE and volume is low while progress tracking is enabled`() {
        val info = discountInfo(currentYearVolume = 1_000_00)
        givenDiscountInfo(info, effectiveTier = NONE, progressTrackingEnabled = true)

        assertThat(producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when effective tier is NONE and progress tracking disabled with no credit`() {
        val info = discountInfo(currentYearVolume = 1_000_00)
        givenDiscountInfo(info, effectiveTier = NONE, progressTrackingEnabled = false)
        givenOriginalCredit(null)

        assertThat(producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns card via progress string when effective tier is NONE but volume qualifies with progress tracking`() {
        val info = discountInfo(currentYearVolume = 2_000_00)
        givenDiscountInfo(info, effectiveTier = NONE, progressTrackingEnabled = true)
        stubMetadataStrings(info)
        every {
            volumePricingStringGenerator.generateProgressPricingString(NONE, now.year)
        } returns CURRENT_YEAR_TITLE

        val result = producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)!!

        assertThat(result.type).isEqualTo(VOLUME_PRICING)
        assertThat(result.title).isEqualTo(NEXT_YEAR_PROGRESS)
        assertThat(result.note).isNull()

        val volumePricingMetaData = result.toPromoDisplayText()
            .ctaNavigationAction!!
            .deferredToClientAction!!
            .volumePricingMetaData!!
        assertThat(volumePricingMetaData.progressData!!.effectiveVolumePricingTier).isNull()
    }

    @Test
    fun `returns card with unqualified fallback title when effective tier is NONE and progress string is null`() {
        val info = discountInfo(currentYearVolume = 2_000_00)
        givenDiscountInfo(info, effectiveTier = NONE, progressTrackingEnabled = true)
        stubMetadataStrings(info)
        every {
            volumePricingStringGenerator.generateProgressPricingString(NONE, now.year)
        } returns CURRENT_YEAR_TITLE
        every { volumePricingStringGenerator.generateProgressString(info.currentYearVolume, NONE) } returns null

        val result = producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)!!

        assertThat(result.type).isEqualTo(VOLUME_PRICING)
        assertThat(result.title).isEqualTo("Eligible for volume pricing!")
        assertThat(result.note).isNull()
    }

    @Test
    fun `returns volume pricing card with populated metadata when retailer has an effective tier`() {
        val info = discountInfo(currentYearTier = SILVER, currentYearVolume = 8_000_00)
        givenDiscountInfo(info, effectiveTier = SILVER, progressTrackingEnabled = true, progressTowardsNextTierBps = 40_00)
        stubMetadataStrings(info)

        val result = producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)!!

        assertThat(result.type).isEqualTo(VOLUME_PRICING)
        assertThat(result.title).isEqualTo("5% off with volume pricing")
        assertThat(result.note).isNull()

        with(result.toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.volumePricingMetaData!!) {
            assertThat(currentYearTitle).isEqualTo(CURRENT_YEAR_TITLE)
            assertThat(currentYearDescription).isEqualTo(CURRENT_YEAR_DESCRIPTION)
            assertThat(nextYearProgress).isEqualTo(NEXT_YEAR_PROGRESS)
            assertThat(progressData!!.progressTowardsNextTierBps).isEqualTo(40_00)
            assertThat(progressData!!.effectiveVolumePricingTier).isNotNull()
        }
    }

    @Test
    fun `returns rollback card when progress tracking is disabled and retailer has an effective tier`() {
        val info = discountInfo(currentYearTier = SILVER, currentYearVolume = 8_000_00)
        givenDiscountInfo(info, effectiveTier = SILVER, progressTrackingEnabled = false, progressTowardsNextTierBps = 40_00)
        givenOriginalCredit(null)
        stubMetadataStrings(info)

        val result = producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)!!

        assertThat(result.type).isEqualTo(VOLUME_PRICING)
        assertThat(result.title).isEqualTo("5% off with volume pricing")
        assertThat(result.note).isEqualTo("10 days left")

        with(result.toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.volumePricingMetaData!!) {
            assertThat(title).isEqualTo("Volume pricing is ending on $FORMATTED_PROGRAM_END_DATE")
            assertThat(description).isEqualTo(
                "You'll have through the end of the year to take advantage of your 5% discount.",
            )
            assertThat(volumePricingTitle).isEqualTo("Volume pricing: 5% off")
            assertThat(volumePricingDescription).isEqualTo("Expires: $FORMATTED_PROGRAM_END_DATE")
            assertThat(creditTitle).isNull()
            assertThat(creditDescription).isNull()
        }
    }

    @Test
    fun `returns rollback card with credit metadata from the remaining volume pricing credit`() {
        val info = discountInfo(currentYearTier = SILVER, currentYearVolume = 8_000_00)
        givenDiscountInfo(info, effectiveTier = SILVER, progressTrackingEnabled = false, progressTowardsNextTierBps = 40_00)
        givenOriginalCredit(moneyOf(1_000_00, USD))
        stubMetadataStrings(info)
        givenRemainingCredit(remainingCredit(amountCents = 250_50, expiresAt = creditExpiry))

        val result = producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)!!

        assertThat(result.type).isEqualTo(VOLUME_PRICING)
        assertThat(result.note).isEqualTo("10 days left")

        with(result.toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.volumePricingMetaData!!) {
            assertThat(title).isEqualTo("Volume pricing is ending on $FORMATTED_PROGRAM_END_DATE")
            assertThat(description).isEqualTo(
                "You'll have through the end of the year to take advantage of your 5% discount, plus we've added " +
                    "$1,000 in credits with Test Brand, auto-applied at checkout.",
            )
            assertThat(volumePricingTitle).isEqualTo("Volume pricing: 5% off")
            assertThat(volumePricingDescription).isEqualTo("Expires: $FORMATTED_PROGRAM_END_DATE")
            assertThat(creditTitle).isEqualTo("Available credits: $250.50")
            assertThat(creditDescription).isEqualTo("Expires: $FORMATTED_CREDIT_EXPIRY")
        }
    }

    @Test
    fun `falls back to a zero balance expiring now when no volume pricing credit remains`() {
        val info = discountInfo(currentYearTier = SILVER, currentYearVolume = 8_000_00)
        givenDiscountInfo(info, effectiveTier = SILVER, progressTrackingEnabled = false, progressTowardsNextTierBps = 40_00)
        givenOriginalCredit(moneyOf(1_000_00, USD))
        stubMetadataStrings(info)
        givenRemainingCredit(null)
        every { moneyFormatter.format(eq(moneyOf(0, USD)), any(), eq(MoneyFormatter.ShowCents.NONZERO)) } returns "$0"

        val result = producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)!!

        with(result.toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.volumePricingMetaData!!) {
            assertThat(creditTitle).isEqualTo("Available credits: $0")
            assertThat(creditDescription).isEqualTo("Expires: Jun 23, 2026")
        }
    }

    @Test
    fun `returns a credits only title for a retailer with no tier and an original credit`() {
        val info = discountInfo(currentYearVolume = 1_000_00)
        givenDiscountInfo(info, effectiveTier = NONE, progressTrackingEnabled = false)
        givenOriginalCredit(moneyOf(1_000_00, USD))
        stubMetadataStrings(info)
        every {
            volumePricingStringGenerator.generateProgressPricingString(NONE, now.year)
        } returns CURRENT_YEAR_TITLE
        every { volumePricingStringGenerator.generateProgressString(info.currentYearVolume, NONE) } returns null
        givenRemainingCredit(remainingCredit(amountCents = 1_000_00, expiresAt = creditExpiry))

        val result = producer.produce(brand = brand, retailer = retailer, sessionData = retailerSessionData)!!

        assertThat(result.title).isEqualTo("$1,000 in volume pricing credits")
        assertThat(result.note).isNull()

        with(result.toPromoDisplayText().ctaNavigationAction!!.deferredToClientAction!!.volumePricingMetaData!!) {
            assertThat(volumePricingTitle).isNull()
            assertThat(volumePricingDescription).isNull()
            assertThat(description).isEqualTo(
                "To thank you for your participation in the volume pricing program, we've added $1,000 in " +
                    "credits with Test Brand, auto-applied at checkout.",
            )
            assertThat(creditTitle).isEqualTo("Available credits: $1,000.00")
        }
    }

    private fun givenSetting(setting: TypedFeatureSetting<Boolean, RetailerSessionData>, value: Boolean) {
        every { settings.get(any<RetailerSessionData>(), setting) } returns value
    }

    private fun givenDiscountInfo(
        info: BrandVolumeDiscountInfo,
        effectiveTier: VolumeBasedDiscountTierEnum,
        progressTrackingEnabled: Boolean,
        progressTowardsNextTierBps: Int = 50_00,
    ) {
        every { volumeBasedDiscountService.getBrandVolumeDiscountInfo(retailerToken, brandToken) } returns info
        every { volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(info, 0) } returns effectiveTier
        every { volumeBasedDiscountService.volumeDiscountProgressTrackingEnabled() } returns progressTrackingEnabled
        every { volumeBasedDiscountService.getProgressTowardsNextTierBps(info) } returns progressTowardsNextTierBps
        every {
            volumeBasedDiscountService.getVolumePricingProgressData(info, effectiveTier)
        } returns VolumePricingProgressData()
        every { volumeBasedDiscountService.getTiers() } returns listOf(SILVER.toProto())
    }

    private fun givenOriginalCredit(credit: FaireMoney?) {
        every {
            volumePricingCreditsDynamoProvider.get(retailerToken, listOf(brandToken))
        } returns if (credit == null) mapOf() else mapOf(brandToken to credit)
    }

    private fun givenRemainingCredit(balance: BrandPageRemainingCreditBalance?) {
        every {
            brandSpecificCreditBalanceFetcher.getRemainingVolumePricingCredit(retailerToken, brandToken)
        } returns balance
    }

    private fun remainingCredit(amountCents: Long, expiresAt: DateTime): BrandPageRemainingCreditBalance {
        return BrandPageRemainingCreditBalance(
            creditToken = null,
            remainingCreditBalance = moneyOf(amountCents, USD),
            remainingCreditExpirationDate = expiresAt.millis,
            creditType = BrandSpecificCreditType.VOLUME_PRICING,
        )
    }

    private fun stubMetadataStrings(info: BrandVolumeDiscountInfo) {
        every {
            volumePricingStringGenerator.generateProgressPricingString(SILVER, now.year)
        } returns CURRENT_YEAR_TITLE
        every {
            volumePricingStringGenerator.generateProgressPricingString(info.currentYearTier, now.year + 1)
        } returns NEXT_YEAR_TITLE
        every {
            volumePricingStringGenerator.generateExplanationStringUsingEitherYear(info, now.year)
        } returns CURRENT_YEAR_DESCRIPTION
        every {
            volumePricingStringGenerator.generateExplanationString(info.currentYearVolume, now.year)
        } returns NEXT_YEAR_DESCRIPTION
        every {
            volumePricingStringGenerator.generateProgressString(info.currentYearVolume, info.currentYearTier)
        } returns NEXT_YEAR_PROGRESS
        every {
            volumePricingStringGenerator.generateCombinePricingString(info, now.year)
        } returns COMBINED_TITLE
    }

    private fun discountInfo(
        currentYearTier: VolumeBasedDiscountTierEnum = NONE,
        currentYearVolume: Long = 0,
        previousYearTier: VolumeBasedDiscountTierEnum = NONE,
        previousYearVolume: Long = 0,
    ): BrandVolumeDiscountInfo = BrandVolumeDiscountInfo(
        currentYearTier = currentYearTier,
        currentYearVolume = currentYearVolume,
        previousYearTier = previousYearTier,
        previousYearVolume = previousYearVolume,
    )
}
