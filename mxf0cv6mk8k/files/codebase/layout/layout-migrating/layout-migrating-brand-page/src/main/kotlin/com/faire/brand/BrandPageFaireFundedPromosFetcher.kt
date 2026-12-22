package com.faire.brand

import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.isMarketEvent
import com.faire.brand.seams.BrandPageElevateDiscount
import com.faire.brand.seams.BrandPageElevateDiscountCandidate
import com.faire.brand.seams.BrandPageElevateDiscountSelector
import com.faire.brand.seams.BrandPageFaireFundedPromoDataLoader
import com.faire.brand.seams.BrandPageOffer
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectDiscountBannerStringBuilder
import com.faire.localization.FaireDateFormat.LONG_DATE
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireFundedPromo
import com.faire.proto.data.Retailer
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTimeZone
import com.faire.brand.promos.FaireFundedPromo as FaireFundedPromoData

@Singleton
class BrandPageFaireFundedPromosFetcher @Inject internal constructor(
    private val clock: Clock,
    private val faireDirectDiscountBannerStringBuilder: FaireDirectDiscountBannerStringBuilder,
    private val brandPromoCollectionFetcher: BrandPromoCollectionFetcher,
    private val openingOrderDiscountChecker: OpeningOrderDiscountChecker,
    private val newArrivalsFreeShippingPromoCalculator: NewArrivalsFreeShippingPromoCalculator,
    private val newArrivalsBrandFetcher: NewArrivalsBrandFetcher,
    private val insiderExclusiveBrandFetcher: InsiderExclusiveBrandFetcher,
    private val dataLoader: BrandPageFaireFundedPromoDataLoader,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun getFaireFundedPromos(
        brand: Brand,
        retailer: Retailer?,
        isFDRetailerWithFOI: Boolean,
    ): List<FaireFundedPromoData> {
        if (retailer == null) return listOf()
        val brandToken = brand.token!!.toToken<BRAND>()
        val retailerToken = retailer.token!!.toToken<RETAILER>()

        val newArrivalBrandTokens = newArrivalsBrandFetcher.getNewArrivalBrands()
        val insiderExclusiveBrandTokens = if (retailer.hasActiveInsiderMembership()) {
            insiderExclusiveBrandFetcher.getInsiderExclusiveBrands()
        } else {
            null
        }
        val newArrivalAndExclusiveTokens = newArrivalBrandTokens + (insiderExclusiveBrandTokens ?: setOf())
        val promoData = dataLoader.loadFaireFundedPromoData(
            retailerToken = retailerToken,
            brandToken = brandToken,
            now = clock.currentDateTime(),
        )

        return listOfNotNull(
            maybeGetOpeningOrderDiscountPromo(retailer, brandToken),
            maybeGetFaireDirectIncentivePromo(
                brandToken = brandToken,
                elevateDiscountCandidates = promoData.elevateSignupDiscountCandidates,
                isFDRetailerWithFOI = isFDRetailerWithFOI,
                retailerBestTimeZone = promoData.retailerBestTimeZone,
            ),
            maybeGetFaireDirectIncentiveWithFoiPromo(
                brand = brand,
                elevateDiscountCandidates = promoData.elevateSignupDiscountCandidates,
                isFDRetailerWithFOI = isFDRetailerWithFOI,
                retailerBestTimeZone = promoData.retailerBestTimeZone,
            ),
            newArrivalsFreeShippingPromoCalculator.maybeGetNewArrivalsFreeShippingPromo(
                brand = brand,
                brandData = promoData.newArrivalsFreeShippingBrandData,
                retailer = retailer,
                newArrivalBrandTokens = newArrivalAndExclusiveTokens,
            ),
            maybeGetOpenCartIncentiveOffer(promoData.openCartFollowupOffer, promoData.retailerBestTimeZone),
        )
    }

    private fun maybeGetFaireDirectIncentivePromo(
        brandToken: Token<BRAND>,
        elevateDiscountCandidates: List<BrandPageElevateDiscountCandidate>,
        isFDRetailerWithFOI: Boolean,
        retailerBestTimeZone: DateTimeZone?,
    ): FaireFundedPromoData? {
        val elevateDiscount = findUnclaimedElevateDiscount(elevateDiscountCandidates)
        if (elevateDiscount == null || isFDRetailerWithFOI) {
            return null
        }
        val endDateMillis = elevateDiscount.expiresAt?.millis

        val discountBanner = if (elevateDiscount.amountBps > 0) {
            faireDirectDiscountBannerStringBuilder.buildPercentageBannerBrandPage(
                brandToken = brandToken.id,
                amountBps = elevateDiscount.amountBps,
                maxAmount = elevateDiscount.maxAmount,
                endDate = endDateMillis,
                retailerTimezone = retailerBestTimeZone,
                dateFormat = LONG_DATE,
            )
        } else {
            faireDirectDiscountBannerStringBuilder.buildFixedAmountBanner(
                brandToken = brandToken.id,
                amount = elevateDiscount.bonusAmount,
                endDate = endDateMillis,
                dateFormat = LONG_DATE,
            )
        }

        return FaireFundedPromoData(
            percentBps = elevateDiscount.amountBps,
            maxPercentageDiscountAmount = elevateDiscount.maxAmount,
            amount = elevateDiscount.bonusAmount,
            title = discountBanner.title,
            description = discountBanner.description,
            promoType = FaireFundedPromo.PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE,
            endDate = endDateMillis,
            formattedStrings = FaireFundedPromoData.FormattedStrings(
                formattedDiscountBps = discountBanner.formattedDiscountBps,
                formattedMaxAmount = discountBanner.formattedMaxPercentageDiscountAmount,
                formattedDiscountAmount = discountBanner.formattedDiscountAmount,
                formattedEndDate = discountBanner.formattedEndDate,
            ),
            retailerTimeZone = getApplicableRetailerTimeZone(retailerBestTimeZone),
        )
    }

    private fun maybeGetFaireDirectIncentiveWithFoiPromo(
        brand: Brand,
        elevateDiscountCandidates: List<BrandPageElevateDiscountCandidate>,
        isFDRetailerWithFOI: Boolean,
        retailerBestTimeZone: DateTimeZone?,
    ): FaireFundedPromoData? {
        val brandToken = brand.token!!.toToken<BRAND>()
        val elevateDiscount = findUnclaimedElevateDiscount(elevateDiscountCandidates)

        if (elevateDiscount == null || !isFDRetailerWithFOI) {
            return null
        }

        val endDateMillis = elevateDiscount.expiresAt?.millis

        val formattedStrings =
            faireDirectDiscountBannerStringBuilder.buildPercentageWithFoiBannerBrandPage(
                brandToken = brandToken.id,
                amountBps = elevateDiscount.amountBps,
                maxAmount = elevateDiscount.maxAmount,
                brandName = brand.name.orEmpty(),
                endDate = endDateMillis,
                retailerTimezone = retailerBestTimeZone,
                dateFormat = LONG_DATE,
            )

        return FaireFundedPromoData(
            percentBps = elevateDiscount.amountBps,
            maxPercentageDiscountAmount = elevateDiscount.maxAmount,
            amount = elevateDiscount.bonusAmount,
            title = formattedStrings.title,
            description = formattedStrings.description,
            promoType = FaireFundedPromo.PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE_WITH_FOI,
            endDate = endDateMillis,
            formattedStrings = FaireFundedPromoData.FormattedStrings(
                formattedDiscountBps = formattedStrings.formattedDiscountBps,
                formattedMaxAmount = formattedStrings.formattedMaxPercentageDiscountAmount,
                formattedDiscountAmount = null,
                formattedEndDate = formattedStrings.formattedEndDate,
            ),
            retailerTimeZone = getApplicableRetailerTimeZone(retailerBestTimeZone),
        )
    }

    private fun maybeGetOpeningOrderDiscountPromo(retailer: Retailer, brandToken: Token<BRAND>): FaireFundedPromoData? {
        val retailerToken = retailer.token!!.toToken<RETAILER>()
        val brandPromoCollections = brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(
            brandToken = brandToken,
            retailerToken = retailerToken,
        )

        if (brandPromoCollections.any { it.promotionalEventType?.isMarketEvent == true }) return null

        val openingOrderDiscountData = openingOrderDiscountChecker.getEligibleDiscountData(
            retailer = OpeningOrderDiscountChecker.OpeningOrderDiscountCheckerRetailer(
                retailerToken = retailerToken,
                lastOrderAt = retailer.lastOrderAt?.let { DateTimes.fromMillis(it) },
            ),
            brandToken = brandToken,
        )

        return openingOrderDiscountData?.let { discountData ->
            FaireFundedPromoData(
                promoType = FaireFundedPromo.PromoType.OPENING_ORDER_DISCOUNT,
                percentBps = discountData.discountBps,
                endDate = discountData.expiresAt,
                recurring = discountData.recurring,
            )
        }
    }

    private fun maybeGetOpenCartIncentiveOffer(
        openCartOffer: BrandPageOffer?,
        retailerBestTimeZone: DateTimeZone?,
    ): FaireFundedPromoData? {
        if (openCartOffer == null) return null

        return FaireFundedPromoData(
            percentBps = openCartOffer.discountBps,
            promoType = FaireFundedPromo.PromoType.OPEN_CART_FOLLOWUP_INCENTIVE,
            endDate = openCartOffer.expireAt?.millis,
            recurring = openCartOffer.recurring,
            retailerTimeZone = getApplicableRetailerTimeZone(retailerBestTimeZone),
        )
    }

    private fun findUnclaimedElevateDiscount(
        candidates: List<BrandPageElevateDiscountCandidate>,
    ): BrandPageElevateDiscount? {
        return BrandPageElevateDiscountSelector.selectUnclaimedElevateDiscount(
            candidates = candidates,
            now = clock.currentDateTime(),
        )
    }

    private fun getApplicableRetailerTimeZone(retailerBestTimeZone: DateTimeZone?): DateTimeZone {
        return retailerBestTimeZone
            ?: DateTimes.forTimeZoneSafe(actionScopedRequestInformation.getIfInScope()?.timeZone)
    }
}
