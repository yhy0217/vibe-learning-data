package com.faire.layout.retailer_assistant

import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Descriptions
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailer_assistant.RetailerAssistantBrandMinimumsLoader.BrandMinimumAmounts
import com.faire.proto.brand.tags.BrandTag
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.DayMonthYear
import com.faire.proto.data.DayMonthYearPeriod
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.Int64Range
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.data.StateOrProvince
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

private const val CURRENT_YEAR = 2026L

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantBrandRecordAssemblerTest {
    private val brand = LayoutBrand(
        token = "b_brand",
        active = true,
        name = "Brand Co",
        url = "https://brand.example",
        acceptsReturns = true,
        description = "Brand-written description.",
        brandTags = listOf(
            BrandTag(tagDefinition = BrandTag.TagDefinition.WOMEN_OWNED),
            BrandTag(tagDefinition = BrandTag.TagDefinition.BLACK_OWNED),
            BrandTag(tagDefinition = BrandTag.TagDefinition.INDIGENOUS_OWNED_CAN),
            BrandTag(tagDefinition = BrandTag.TagDefinition.SMALL_BATCH),
        ),
    )
    private val minimums = BrandMinimumAmounts(
        firstOrderMinimumAmount = usd(100_00),
        reorderMinimumAmount = usd(50_00),
        effectiveMinimumOrderAmount = usd(100_00),
        faireSourceMinimumOrderAmount = null,
    )

    @Test
    fun `assembles the brand's retailer-facing fields`() {
        val deliveryEstimate = RetailerAssistantBrand.DeliveryEstimate(
            estimatedGetByDateRange = DayMonthYearPeriod(
                startDayAt = DayMonthYear(day = 3, month = 6, year = 2026),
                endDayAt = DayMonthYear(day = 7, month = 6, year = 2026),
            ),
            shippingTimeDaysRange = Int64Range(lowerBound = 2, upperBound = 5),
        )
        val insiderBenefits = ApplicableMembershipBenefits()

        val result = toBrand(
            deliveryEstimate = deliveryEstimate,
            insiderBenefits = insiderBenefits,
            isFirstOrder = false,
        )

        with(result) {
            assertThat(url).isEqualTo("https://brand.example")
            assertThat(acceptsReturns).isTrue()
            assertThat(firstOrderMinimumAmount).isEqualTo(usd(100_00))
            assertThat(reorderMinimumAmount).isEqualTo(usd(50_00))
            assertThat(minimumOrderAmount).isEqualTo(usd(100_00))
            assertThat(faireSourceMinimumOrderAmount).isNull()
            assertThat(isFirstOrder).isFalse()
            assertThat(this.deliveryEstimate).isEqualTo(deliveryEstimate)
            assertThat(this.insiderBenefits).isEqualTo(insiderBenefits)
            assertThat(description).isEqualTo("Brand-written description.")
            assertThat(selfReportedLeadTimeDays).isNull()
            assertThat(observedLeadTimeDaysRange).isNull()
            assertThat(isTopShop).isFalse()
            assertThat(madeInCountry).isNull()
        }
    }

    @Test
    fun `sets isTopShop to true when LayoutBrand isTopShop is true`() {
        val result = toBrand(brand = brand.copy(isTopShop = true))

        assertThat(result.isTopShop).isTrue()
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = [false])
    fun `sets isTopShop to false when LayoutBrand isTopShop is false or null`(isTopShop: Boolean?) {
        val result = toBrand(brand = brand.copy(isTopShop = isTopShop))

        assertThat(result.isTopShop).isFalse()
    }

    @Test
    fun `parses the brand's based-in country and state codes`() {
        val result = toBrand(brand = brand.copy(basedInCity = "Brooklyn", basedInState = "NY", basedInCountry = "USA"))

        assertThat(result.basedInCity).isEqualTo("Brooklyn")
        assertThat(result.basedInState).isEqualTo(StateOrProvince.USA_NY)
        assertThat(result.basedInCountry).isEqualTo(ISO3166Alpha3.USA)
    }

    @Test
    fun `leaves the based-in country and state unset when the codes are blank or unrecognized`() {
        val blank = toBrand(brand = brand.copy(basedInState = "", basedInCountry = ""))
        val unrecognized = toBrand(brand = brand.copy(basedInState = "Nowhere", basedInCountry = "XYZ"))

        assertThat(blank.basedInState).isNull()
        assertThat(blank.basedInCountry).isNull()
        assertThat(unrecognized.basedInState).isNull()
        assertThat(unrecognized.basedInCountry).isNull()
    }

    @Test
    fun `parses the brand's made-in country code`() {
        val result = toBrand(brand = brand.copy(madeInCountry = "FRA"))

        assertThat(result.madeInCountry).isEqualTo(ISO3166Alpha3.FRA)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", "XYZ"])
    fun `leaves the made-in country unset when the code is null, blank, or unrecognized`(madeInCountry: String?) {
        val result = toBrand(brand = brand.copy(madeInCountry = madeInCountry))

        assertThat(result.madeInCountry).isNull()
    }

    @Test
    fun `keeps the self-reported lead time apart from the observed range`() {
        val result = toBrand(
            brand = brand.copy(leadTimeDays = 10, lowerBoundLeadTimeDays = 3, upperBoundLeadTimeDays = 7),
        )

        assertThat(result.selfReportedLeadTimeDays).isEqualTo(10L)
        assertThat(result.observedLeadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 3, upperBound = 7))
    }

    @Test
    fun `fills both observed lead time ends from a lone bound`() {
        val result = toBrand(brand = brand.copy(lowerBoundLeadTimeDays = 4, upperBoundLeadTimeDays = null))

        assertThat(result.observedLeadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 4, upperBound = 4))
    }

    @Test
    fun `sets the brand's resolved free-shipping offers`() {
        val shippingAndBenefits = ShippingAndBenefits(
            freeShippingOffers = listOf(
                FreeShippingOffer(reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING),
                FreeShippingOffer(reason = FreeShippingReason.BRAND_DISCOUNT, threshold = usd(200_00)),
            ),
        )

        val result = toBrand(shippingAndBenefits = shippingAndBenefits)

        assertThat(result.shippingAndBenefits).isEqualTo(shippingAndBenefits)
    }

    @Test
    fun `keeps an empty offer list when no free-shipping offer applies`() {
        val result = toBrand(shippingAndBenefits = ShippingAndBenefits(freeShippingOffers = listOf()))

        assertThat(result.shippingAndBenefits).isEqualTo(ShippingAndBenefits(freeShippingOffers = listOf()))
    }

    @Test
    fun `leaves shipping and benefits unset when the offers are unknown`() {
        val result = toBrand(shippingAndBenefits = null)

        assertThat(result.shippingAndBenefits).isNull()
    }

    @Test
    fun `replaces the minimum order amount with the Faire Source minimum when it applies`() {
        val result = toBrand(minimums = minimums.copy(faireSourceMinimumOrderAmount = usd(25_00)))

        assertThat(result.minimumOrderAmount).isNull()
        assertThat(result.faireSourceMinimumOrderAmount).isEqualTo(usd(25_00))
    }

    @Test
    fun `leaves the minimum order amount unset when there is no effective minimum`() {
        val result = toBrand(minimums = minimums.copy(effectiveMinimumOrderAmount = null))

        assertThat(result.minimumOrderAmount).isNull()
        assertThat(result.faireSourceMinimumOrderAmount).isNull()
        assertThat(result.firstOrderMinimumAmount).isEqualTo(usd(100_00))
    }

    @Test
    fun `omits reviews when the brand has too few reviews to be rated`() {
        val result = toBrand(
            reviewSummary = reviewSummary(reviewCount = 2, reviewCountByRating = mapOf(5L to 2L)),
            rating = null,
        )

        assertThat(result.reviews).isNull()
    }

    @Test
    fun `preserves full 1-to-5 rating breakdown in brandReviewCountByRating`() {
        val reviewCountByRating = mapOf(1L to 1L, 2L to 2L, 3L to 1L, 4L to 3L, 5L to 4L)
        val result = toBrand(
            reviewSummary = reviewSummary(reviewCount = 11, reviewCountByRating = reviewCountByRating),
            rating = 4.5f,
        )

        assertThat(result.reviews).isEqualTo(
            RetailerAssistantBrand.Reviews(
                brandOverallRating = 4.5f,
                brandTotalReviews = 11,
                brandReviewCountByRating = reviewCountByRating,
            ),
        )
    }

    @Test
    fun `preserves non-empty brandReviewCountByRating when no five-star reviews exist`() {
        val reviewCountByRating = mapOf(1L to 1L, 4L to 2L)
        val result = toBrand(
            reviewSummary = reviewSummary(reviewCount = 3, reviewCountByRating = reviewCountByRating),
            rating = 3.0f,
        )

        assertThat(result.reviews).isEqualTo(
            RetailerAssistantBrand.Reviews(
                brandOverallRating = 3.0f,
                brandTotalReviews = 3,
                brandReviewCountByRating = reviewCountByRating,
            ),
        )
    }

    @Test
    fun `leaves brandReviewCountByRating empty when summary reviewCountByRating is empty`() {
        val result = toBrand(reviewSummary = reviewSummary(reviewCount = 3), rating = 4.5f)

        assertThat(result.reviews).isEqualTo(
            RetailerAssistantBrand.Reviews(
                brandOverallRating = 4.5f,
                brandTotalReviews = 3,
                brandReviewCountByRating = mapOf(),
            ),
        )
    }

    @Test
    fun `keeps only allowed brand tags in priority order`() {
        val result = toBrand(
            allowedBrandTagDefinitions = setOf(
                BrandTag.TagDefinition.BLACK_OWNED,
                BrandTag.TagDefinition.WOMEN_OWNED,
                BrandTag.TagDefinition.SMALL_BATCH,
            ),
        )

        assertThat(result.brandTags).containsExactly(
            BrandTag.TagDefinition.SMALL_BATCH,
            BrandTag.TagDefinition.WOMEN_OWNED,
            BrandTag.TagDefinition.BLACK_OWNED,
        )
    }

    @Test
    fun `drops unknown brand tags`() {
        val result = toBrand(
            brand = brand.copy(
                brandTags = listOf(
                    BrandTag(tagDefinition = BrandTag.TagDefinition.TAG_DEFINITION_UNKNOWN),
                    BrandTag(tagDefinition = BrandTag.TagDefinition.WOMEN_OWNED),
                ),
            ),
            allowedBrandTagDefinitions = setOf(
                BrandTag.TagDefinition.TAG_DEFINITION_UNKNOWN,
                BrandTag.TagDefinition.WOMEN_OWNED,
            ),
        )

        assertThat(result.brandTags).containsExactly(BrandTag.TagDefinition.WOMEN_OWNED)
    }

    @Test
    fun `sends the creation year only when it is between 1000 and the current year`() {
        fun creationYearOf(creationYear: Long?): Long? {
            return toBrand(brand = brand.copy(creationYear = creationYear)).creationYear
        }

        assertThat(creationYearOf(1000)).isEqualTo(1000L)
        assertThat(creationYearOf(CURRENT_YEAR)).isEqualTo(CURRENT_YEAR)
        assertThat(creationYearOf(999)).isNull()
        assertThat(creationYearOf(CURRENT_YEAR + 1)).isNull()
        assertThat(creationYearOf(null)).isNull()
    }

    @Test
    fun `sends when the brand first became active`() {
        val result = toBrand(brand = brand.copy(firstActiveAt = 1_700_000_000_000))

        assertThat(result.firstActiveAtMillis).isEqualTo(1_700_000_000_000L)
    }

    @Test
    fun `resolves the last paused day for a New York brand in summer`() {
        assertLastPausedDay(zoneId = "America/New_York", year = 2026, month = 7, day = 20)
    }

    @Test
    fun `resolves the last paused day for a Paris brand in summer`() {
        assertLastPausedDay(zoneId = "Europe/Paris", year = 2026, month = 7, day = 20)
    }

    @Test
    fun `resolves the last paused day for a Sydney brand in summer`() {
        assertLastPausedDay(zoneId = "Australia/Sydney", year = 2027, month = 1, day = 20)
    }

    @Test
    fun `resolves the last paused day for an Auckland brand in summer`() {
        assertLastPausedDay(zoneId = "Pacific/Auckland", year = 2027, month = 1, day = 20)
    }

    @Test
    fun `leaves the vacation unset unless both dates are set in order`() {
        fun vacationOf(startsAt: Long?, endsAt: Long?): RetailerAssistantBrand.Vacation? {
            return toBrand(brand = brand.copy(vacationStartDate = startsAt, vacationEndDate = endsAt)).vacation
        }

        assertThat(vacationOf(startsAt = 1_000, endsAt = null)).isNull()
        assertThat(vacationOf(startsAt = null, endsAt = 1_000)).isNull()
        assertThat(vacationOf(startsAt = 2_000, endsAt = 1_000)).isNull()
        assertThat(vacationOf(startsAt = 1_000, endsAt = 1_000)).isNotNull()
    }

    @Test
    fun `prefers the localized description and truncates it`() {
        val localizedDescription = "é".repeat(Descriptions.MAX_BRAND_DESCRIPTION_LENGTH + 10)

        val result = toBrand(localizedDescription = localizedDescription)

        assertThat(result.description).isEqualTo(
            Descriptions.truncate(localizedDescription, Descriptions.MAX_BRAND_DESCRIPTION_LENGTH),
        )
        assertThat(result.description).isNotEqualTo(localizedDescription)
    }

    @Test
    fun `falls back to brand description when localized description is blank`() {
        val result = toBrand(localizedDescription = "   ")

        assertThat(result.description).isEqualTo("Brand-written description.")
    }

    @Test
    fun `leaves description unset when localized and brand descriptions are blank`() {
        val result = toBrand(
            brand = brand.copy(description = "   "),
            localizedDescription = "",
        )

        assertThat(result.description).isNull()
    }

    @Test
    fun `sets resolved exclusivity on the brand`() {
        val result = toBrand(
            exclusivity = RetailerAssistantBrand.Exclusivity(
                blockingState = ExclusivityAvailabilityState.State.ZIPCODE_BLOCKED,
            ),
        )

        assertThat(result.exclusivity).isEqualTo(
            RetailerAssistantBrand.Exclusivity(
                blockingState = ExclusivityAvailabilityState.State.ZIPCODE_BLOCKED,
            ),
        )
    }

    @Test
    fun `keeps an empty exclusivity message when resolved as not blocked and leaves it unset when unknown`() {
        val resolvedNotBlocked = toBrand(exclusivity = RetailerAssistantBrand.Exclusivity())
        val unresolved = toBrand(exclusivity = null)

        assertThat(resolvedNotBlocked.exclusivity).isEqualTo(RetailerAssistantBrand.Exclusivity(blockingState = null))
        assertThat(unresolved.exclusivity).isNull()
    }

    private fun toBrand(
        brand: LayoutBrand = this.brand,
        localizedDescription: String? = null,
        minimums: BrandMinimumAmounts? = this.minimums,
        reviewSummary: BrandReviewSummary? = null,
        rating: Float? = null,
        allowedBrandTagDefinitions: Set<BrandTag.TagDefinition> = setOf(),
        isFirstOrder: Boolean = true,
        deliveryEstimate: RetailerAssistantBrand.DeliveryEstimate = RetailerAssistantBrand.DeliveryEstimate(),
        insiderBenefits: ApplicableMembershipBenefits? = null,
        shippingAndBenefits: ShippingAndBenefits? = null,
        exclusivity: RetailerAssistantBrand.Exclusivity? = null,
    ): RetailerAssistantBrand {
        return RetailerAssistantBrandRecordAssembler.toBrand(
            brand = brand,
            localizedDescription = localizedDescription,
            minimums = minimums,
            reviewSummary = reviewSummary,
            rating = rating,
            allowedBrandTagDefinitions = allowedBrandTagDefinitions,
            isFirstOrder = isFirstOrder,
            currentYear = CURRENT_YEAR,
            deliveryEstimate = deliveryEstimate,
            insiderBenefits = insiderBenefits,
            shippingAndBenefits = shippingAndBenefits,
            exclusivity = exclusivity,
        )
    }

    private fun assertLastPausedDay(zoneId: String, year: Int, month: Int, day: Int) {
        val zone = DateTimeZone.forID(zoneId)
        val startsAt = DateTime(year, month, day - 5, 0, 0, 0, zone).millis
        val endsAt = DateTime(year, month, day, 23, 59, 59, zone).millis

        val result = toBrand(brand = brand.copy(vacationStartDate = startsAt, vacationEndDate = endsAt))

        assertThat(result.vacation).isEqualTo(
            RetailerAssistantBrand.Vacation(
                startsAtMillis = startsAt,
                endsAtMillis = endsAt,
                lastPausedDay = DayMonthYear(day = day, month = month, year = year),
            ),
        )
    }

    private fun reviewSummary(
        reviewCount: Long,
        reviewCountByRating: Map<Long, Long> = mapOf(),
    ): BrandReviewSummary {
        return BrandReviewSummary(
            rating = 4.5f,
            reviewCount = reviewCount,
            reviewCountByRating = reviewCountByRating,
            averageRatingByMetricName = mapOf(),
        )
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")
}
