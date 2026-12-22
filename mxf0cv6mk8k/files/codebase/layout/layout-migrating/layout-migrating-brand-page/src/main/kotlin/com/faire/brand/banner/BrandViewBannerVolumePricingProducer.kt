@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.promos.CondensedClientNavigationActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_PROGRAM_END_DATE
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction.VolumePricingMetaData
import com.faire.proto.data.Retailer
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumePricingStringGenerator
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum.NONE
import com.faire.relationship_statistics.VolumePricingCreditsDynamoProvider
import com.faire.relationship_statistics.toProto
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Days

@Singleton
class BrandViewBannerVolumePricingProducer @Inject internal constructor(
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
    private val volumePricingCreditsDynamoProvider: VolumePricingCreditsDynamoProvider,
    private val brandSpecificCreditBalanceFetcher: BrandPageBrandSpecificCreditBalanceFetcher,
    private val volumePricingStringGenerator: CoreVolumePricingStringGenerator,
    private val moneyFormatter: MoneyFormatter,
    private val dateFormatter: DateFormatter,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        retailer: Retailer?,
        sessionData: SessionData,
    ): PromoDisplayInfo? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)

        if (retailer == null || retailerSessionData == null ||
            !settings.get(retailerSessionData, CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207)
            || settings.get(retailerSessionData, CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021)
        ) {
            return null
        }

        val retailerToken = retailer.token!!.toToken<RETAILER>()
        val brandToken = brand.token!!.toToken<BRAND>()

        val brandVolumeDiscountInfo = volumeBasedDiscountService.getBrandVolumeDiscountInfo(
            retailerToken = retailerToken,
            brandToken = brandToken,
        ) ?: return null
        val effectiveTier = volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(brandVolumeDiscountInfo, 0)
        val progressTrackingEnabled = volumeBasedDiscountService.volumeDiscountProgressTrackingEnabled()
        // Simple heuristic - we only show it if the retailer is tracking
        // close-ish to a range where hitting a tier is feasible
        if (effectiveTier == NONE && brandVolumeDiscountInfo.currentYearVolume < 2000_00 && progressTrackingEnabled) {
            return null
        }
        val creditAmount = if (progressTrackingEnabled) {
            null
        } else {
            volumePricingCreditsDynamoProvider.get(retailerToken, listOf(brandToken))[brandToken]
        }
        if (effectiveTier == NONE && !progressTrackingEnabled && creditAmount == null) {
            return null
        }

        val (title, _) = if (effectiveTier == NONE) {
            val description = volumePricingStringGenerator.generateProgressString(
                currentYearVolume = brandVolumeDiscountInfo.currentYearVolume,
                currentTier = effectiveTier,
            )
            val title = if (!progressTrackingEnabled) {
                val formattedCreditDollars = moneyFormatter.format(creditAmount!!, true, MoneyFormatter.ShowCents.NEVER)
                stringTranslator.get("brand_view.volume_pricing.modal.volume_pricing_title_credits", formattedCreditDollars)
            } else if (description != null) {
                // The condensed view does not use description field so we put
                // that information in the title
                description
            } else {
                stringTranslator.get("brand_view.volume_pricing.modal.volume_pricing_title_unqualified")
            }

            Pair(title, description)
        } else {
            val title = stringTranslator.get(
                "brand_view.volume_pricing.modal.volume_pricing_title",
                effectiveTier.discountPct(),
            )
            val description = volumePricingStringGenerator.generateExplanationStringUsingEitherYear(
                brandVolumeDiscountInfo = brandVolumeDiscountInfo,
                currentYear = clock.currentDateTime().year,
            )
            Pair(title, description)
        }
        val ctaText = stringTranslator.get("brand_view.promo.cta.see_details")
        val volumePricingMetaData = getVolumePricingMetaData(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandVolumeDiscountInfo = brandVolumeDiscountInfo,
            effectiveTier = effectiveTier,
            brandName = brand.name!!,
            creditAmount = creditAmount,
        )

        val note = if (!progressTrackingEnabled && effectiveTier != NONE) {
            val endDate = settings.get(VOLUME_PRICING_PROGRAM_END_DATE)
            val currentDay = clock.currentDateTime()
            val days = Days.daysBetween(currentDay, endDate).days

            stringTranslator.get(
                "brand_view.volume_pricing.modal.volume_pricing_note",
                mapOf("count" to days),
            )
        } else {
            null
        }

        return CondensedClientNavigationActionDisplayInfo.volumePricing(
            title = title,
            note = note,
            ctaText = ctaText,
            volumePricingMetaData = volumePricingMetaData,
        )
    }

    private fun getVolumePricingMetaData(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        brandVolumeDiscountInfo: CoreVolumeBasedDiscountService.BrandVolumeDiscountInfo,
        effectiveTier: VolumeBasedDiscountTierEnum,
        brandName: String,
        creditAmount: FaireMoney?,
    ): VolumePricingMetaData {
        val currentYear = clock.currentDateTime().year
        val currentYearTitle = volumePricingStringGenerator.generateProgressPricingString(
            tier = effectiveTier,
            year = currentYear,
        )
        val currentYearDescription = volumePricingStringGenerator.generateExplanationStringUsingEitherYear(
            brandVolumeDiscountInfo = brandVolumeDiscountInfo,
            currentYear = currentYear,
        )
        val nextYearTitle = volumePricingStringGenerator.generateProgressPricingString(
            tier = brandVolumeDiscountInfo.currentYearTier,
            year = currentYear + 1,
        )
        val nextYearDescription = volumePricingStringGenerator.generateExplanationString(
            volume = brandVolumeDiscountInfo.currentYearVolume,
            year = currentYear,
        )
        val nextYearProgress = volumePricingStringGenerator.generateProgressString(
            currentYearVolume = brandVolumeDiscountInfo.currentYearVolume,
            currentTier = brandVolumeDiscountInfo.currentYearTier,
        )
        val combinedTitle = volumePricingStringGenerator.generateCombinePricingString(
            brandVolumeDiscountInfo = brandVolumeDiscountInfo,
            year = currentYear,
        )
        val effectiveVolumePricingTier = if (effectiveTier == NONE) {
            null
        } else {
            effectiveTier.toProto()
        }
        val progressTowardsNextTierBps = volumeBasedDiscountService.getProgressTowardsNextTierBps(
            brandVolumeDiscountInfo,
        )
        val currentYearVolumePricingTier = if (brandVolumeDiscountInfo.currentYearTier == NONE) {
            null
        } else {
            brandVolumeDiscountInfo.currentYearTier.toProto()
        }

        val volumePricingProgressData = volumeBasedDiscountService.getVolumePricingProgressData(
            brandVolumeDiscountInfo,
            effectiveTier,
        )

        val progressData = VolumePricingMetaData.ProgressData(
            volumePricingTiers = volumeBasedDiscountService.getTiers(),
            progressTowardsNextTierBps = progressTowardsNextTierBps,
            currentYearVolumePricingTier = currentYearVolumePricingTier,
            nextVolumePricingTier = brandVolumeDiscountInfo.currentYearTier.nextTier()?.toProto(),
            effectiveVolumePricingTier = effectiveVolumePricingTier,
        )

        val progressTrackingEnabled = volumeBasedDiscountService.volumeDiscountProgressTrackingEnabled()

        if (progressTrackingEnabled) {
            return VolumePricingMetaData(
                currentYearTitle = currentYearTitle,
                currentYearDescription = currentYearDescription,
                nextYearTitle = nextYearTitle,
                nextYearDescription = nextYearDescription,
                nextYearProgress = nextYearProgress,
                useCombinedLine = brandVolumeDiscountInfo.currentYearVolume >= brandVolumeDiscountInfo.previousYearVolume,
                combinedTitle = combinedTitle,
                progressData = progressData,
                volumePricingProgressData = volumePricingProgressData,
            )
        }

        val programEndDate = settings.get(VOLUME_PRICING_PROGRAM_END_DATE)!!
        val formattedProgramEndDate = dateFormatter.format(programEndDate, FaireDateFormat.SHORT_DATE_WITH_YEAR)
        val title = stringTranslator.get(
            "brand_view.volume_pricing.modal.rollback_title",
            formattedProgramEndDate,
        )

        val formattedCreditDollars = creditAmount?.let {
            moneyFormatter.format(it, true, MoneyFormatter.ShowCents.NEVER)
        }
        val description = if (effectiveTier != NONE && creditAmount != null) {
            stringTranslator.get(
                "brand_view.volume_pricing.modal.rollback_description",
                effectiveTier.discountPct(),
                formattedCreditDollars!!,
                brandName,
            )
        } else if (creditAmount == null) {
            stringTranslator.get(
                "brand_view.volume_pricing.modal.rollback_description_discount",
                effectiveTier.discountPct(),
            )
        } else {
            stringTranslator.get(
                "brand_view.volume_pricing.modal.rollback_description_credits",
                formattedCreditDollars!!,
                brandName,
            )
        }

        val volumePricingTitle = if (effectiveTier != NONE) {
            stringTranslator.get(
                "brand_view.volume_pricing.modal.rollback_volume_title",
                effectiveTier.discountPct(),
            )
        } else {
            null
        }

        val volumePricingDescription = if (effectiveTier != NONE) {
            stringTranslator.get(
                "brand_view.volume_pricing.modal.rollback_volume_description",
                formattedProgramEndDate,
            )
        } else {
            null
        }

        val (creditTitle, creditDescription) = if (creditAmount != null) {
            val remainingCreditInfo = brandSpecificCreditBalanceFetcher
                .getRemainingVolumePricingCredit(retailerToken, brandToken)

            val remainingCreditDollars = remainingCreditInfo?.remainingCreditBalance ?: moneyOf(0, USD)
            val formattedRemainingDollars = moneyFormatter.format(remainingCreditDollars, true, MoneyFormatter.ShowCents.NONZERO)
            val creditTitle = stringTranslator.get(
                "brand_view.volume_pricing.modal.rollback_credit_title",
                formattedRemainingDollars,
            )

            val creditExpiry =
                remainingCreditInfo?.remainingCreditExpirationDate?.let { DateTimes.fromMillis(it) } ?: clock.currentDateTime()
            val formattedCreditExpiry = dateFormatter.format(creditExpiry, FaireDateFormat.SHORT_DATE_WITH_YEAR)
            val creditDescription = stringTranslator.get(
                "brand_view.volume_pricing.modal.rollback_credit_description",
                formattedCreditExpiry,
            )
            Pair(creditTitle, creditDescription)
        } else {
            Pair(null, null)
        }

        return VolumePricingMetaData(
            title = title,
            description = description,
            volumePricingTitle = volumePricingTitle,
            volumePricingDescription = volumePricingDescription,
            creditTitle = creditTitle,
            creditDescription = creditDescription,
        )
    }
}
