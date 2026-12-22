package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.grow_with_faire.CoreGrowWithFaireChallengeService
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutServiceGrowWithFaireService @Inject internal constructor(
    private val coreGrowWithFaireChallengeService: CoreGrowWithFaireChallengeService,
) {
    fun shouldShowBanner(retailerToken: Token<RETAILER>): Boolean =
        coreGrowWithFaireChallengeService.shouldShowBanner(retailerToken)

    fun getEnrolmentDetailsWithoutEnabledCheck(
        retailerToken: Token<RETAILER>,
        includeTipPrefixInTipContent: Boolean = true,
    ): LayoutGrowWithFaireDetails? =
        coreGrowWithFaireChallengeService.getEnrolmentDetailsWithoutEnabledCheck(
            retailerToken = retailerToken,
            includeTipPrefixInTipContent = includeTipPrefixInTipContent,
        )?.toLayout()

    fun isFeatureEnabled(): Boolean =
        coreGrowWithFaireChallengeService.isFeatureEnabled()

    fun isInChallengePeriod(retailerToken: Token<RETAILER>): Boolean =
        coreGrowWithFaireChallengeService.isInChallengePeriod(retailerToken)

    fun isInEnrolmentPeriod(retailerToken: Token<RETAILER>): Boolean =
        coreGrowWithFaireChallengeService.isInEnrolmentPeriod(retailerToken)

    private fun CoreGrowWithFaireChallengeService.GrowWithFaireDetails.toLayout(): LayoutGrowWithFaireDetails = LayoutGrowWithFaireDetails(
        enrolled = enrolled,
        currentSpend = currentSpend,
        targetSpend = targetSpend,
        discountPercent = discountPercent,
        tipPrefix = tipPrefix,
        tip = tip,
        tipCtaText = tipCtaText,
        tipCtaLink = tipCtaLink,
    )

    data class LayoutGrowWithFaireDetails(
        val enrolled: Boolean,
        val currentSpend: FaireMoney?,
        val targetSpend: FaireMoney,
        val discountPercent: Long,
        val tipPrefix: String?,
        val tip: String?,
        val tipCtaText: String?,
        val tipCtaLink: String?,
    )
}
