package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.address.StateOrProvinceData
import com.faire.brand.BrandTagPrioritySorter
import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Descriptions
import com.faire.common.toDayMonthYear
import com.faire.proto.brand.tags.BrandTag
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.layout.LayoutBrand
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

private const val MIN_CREATION_YEAR = 1000L
private const val LAST_PAUSED_DAY_OFFSET_MINUTES = 630

internal object RetailerAssistantBrandRecordAssembler {
    fun toBrand(
        brand: LayoutBrand,
        localizedDescription: String?,
        minimums: RetailerAssistantBrandMinimumsLoader.BrandMinimumAmounts?,
        reviewSummary: BrandReviewSummary?,
        rating: Float?,
        allowedBrandTagDefinitions: Set<BrandTag.TagDefinition>,
        isFirstOrder: Boolean,
        currentYear: Long,
        deliveryEstimate: RetailerAssistantBrand.DeliveryEstimate,
        insiderBenefits: ApplicableMembershipBenefits?,
        shippingAndBenefits: RetailerAssistantBrand.ShippingAndBenefits?,
        exclusivity: RetailerAssistantBrand.Exclusivity? = null,
    ): RetailerAssistantBrand {
        val basedInCountry = Country.fromIsoCode(brand.basedInCountry)
        return RetailerAssistantBrand(
            brandToken = brand.token,
            name = brand.name,
            url = brand.url,
            acceptsReturns = brand.acceptsReturns,
            firstOrderMinimumAmount = minimums?.firstOrderMinimumAmount,
            reorderMinimumAmount = minimums?.reorderMinimumAmount,
            reviews = toReviews(reviewSummary, rating),
            minimumOrderAmount = minimums?.effectiveMinimumOrderAmount
                ?.takeIf { minimums.faireSourceMinimumOrderAmount == null },
            isFirstOrder = isFirstOrder,
            faireSourceMinimumOrderAmount = minimums?.faireSourceMinimumOrderAmount,
            deliveryEstimate = deliveryEstimate,
            insiderBenefits = insiderBenefits,
            shippingAndBenefits = shippingAndBenefits,
            selfReportedLeadTimeDays = brand.leadTimeDays,
            observedLeadTimeDaysRange = RetailerAssistantInt64Ranges.fromBounds(
                lowerBound = brand.lowerBoundLeadTimeDays,
                upperBound = brand.upperBoundLeadTimeDays,
            ),
            description = (
                localizedDescription?.takeIf { it.isNotBlank() }
                    ?: brand.description?.takeIf { it.isNotBlank() }
                )?.let {
                Descriptions.truncate(it, Descriptions.MAX_BRAND_DESCRIPTION_LENGTH)
            },
            basedInCity = brand.basedInCity,
            basedInState = StateOrProvinceData.from(brand.basedInState, basedInCountry)?.toProto(),
            basedInCountry = basedInCountry?.iso3166alpha3,
            activeProductsCount = brand.activeProductsCount,
            numberOfStockists = brand.numberOfStockists,
            creationYear = brand.creationYear?.takeIf { it in MIN_CREATION_YEAR..currentYear },
            firstActiveAtMillis = brand.firstActiveAt,
            vacation = toVacation(startsAtMillis = brand.vacationStartDate, endsAtMillis = brand.vacationEndDate),
            brandTags = BrandTagPrioritySorter.sort(brand.brandTags)
                .mapNotNull { tag ->
                    tag.tagDefinition?.takeIf {
                        it != BrandTag.TagDefinition.TAG_DEFINITION_UNKNOWN && it in allowedBrandTagDefinitions
                    }
                },
            exclusivity = exclusivity,
            isTopShop = brand.isTopShop == true,
            madeInCountry = Country.fromIsoCode(brand.madeInCountry)?.iso3166alpha3,
        )
    }

    private fun toVacation(startsAtMillis: Long?, endsAtMillis: Long?): RetailerAssistantBrand.Vacation? {
        if (startsAtMillis == null || endsAtMillis == null || startsAtMillis > endsAtMillis) return null
        return RetailerAssistantBrand.Vacation(
            startsAtMillis = startsAtMillis,
            endsAtMillis = endsAtMillis,
            lastPausedDay = DateTime(endsAtMillis, DateTimeZone.UTC)
                .minusMinutes(LAST_PAUSED_DAY_OFFSET_MINUTES)
                .toLocalDate()
                .toDayMonthYear(),
        )
    }

    private fun toReviews(summary: BrandReviewSummary?, rating: Float?): RetailerAssistantBrand.Reviews? {
        if (summary == null || rating == null) return null
        return RetailerAssistantBrand.Reviews(
            brandOverallRating = rating,
            brandTotalReviews = summary.reviewCount,
            brandReviewCountByRating = summary.reviewCountByRating,
        )
    }
}
