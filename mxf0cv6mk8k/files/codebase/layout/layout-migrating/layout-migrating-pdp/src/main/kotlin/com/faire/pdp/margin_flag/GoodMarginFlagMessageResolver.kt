package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.localization.StringTranslator
import com.faire.pdp.producers.VerifiedPriceBadgeResolver
import com.faire.pricing_parity.VerifiedExternalPriceFetcher
import com.faire.proto.data.PdpMarginFlag
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextSegment
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.math.RoundingMode

private const val PERCENT_DECIMAL_SHIFT = 2
private const val PATH_IDENTIFIER_DELIMITER = "|"

/** The selected option and its context, already resolved for this retailer. */
internal data class GoodMarginFlagRequest(
    val optionToken: Token<PRODUCT_OPTION>,
    val categoryPath: String,
    val market: GoodMarginFlagMarket,
    val resolvePrices: () -> GoodMarginFlagPrices,
)

/**
 * Decides whether the selected option gets a good margin flag and builds it: excluded options and options with no
 * category median get none, then [GoodMarginFlagCalculator] applies the threshold. An excluded options store that threw
 * also means no flag, and is counted in [GoodMarginFlagFailureMetric]. Neither store can tell a timed-out or exhausted
 * Dynamo read from a missing row, so those are not counted. The tooltip calls the margin verified when the option's MSRP
 * is externally verified, read the same way as the PDP verified price badge, and estimated otherwise.
 *
 * Displayed percentages are whole numbers, and the displayed gap is the difference of the displayed margin and
 * median so the tooltip's numbers add up. The tooltip names the peer category (the C3, or its parent C2 when the batch
 * fell back) in the session's locale, falling back to the batch's English name. [PdpMarginFlag]'s analysis fields
 * carry the unrounded values and the English name.
 */
@Singleton
internal class GoodMarginFlagMessageResolver @Inject constructor(
    private val categoryMedianStore: GoodMarginFlagCategoryMedianStore,
    private val categoryNames: GoodMarginFlagCategoryNames,
    private val excludedOptionsStore: GoodMarginFlagExcludedOptionsStore,
    private val stringTranslator: StringTranslator,
    private val verifiedExternalPriceFetcher: VerifiedExternalPriceFetcher,
) {
    fun resolve(request: GoodMarginFlagRequest): PdpMarginFlag? {
        when (excludedOptionsStore.isExcluded(request.optionToken)) {
            false -> Unit
            true -> return null
            null -> return failed(GoodMarginFlagFailureMetric.Reason.EXCLUDED_OPTIONS_UNAVAILABLE)
        }
        val median = categoryMedianStore.get(request.categoryPath, request.market) ?: return null
        val prices = request.resolvePrices()
        val evaluation = GoodMarginFlagCalculator.evaluate(
            msrp = prices.msrp,
            discountedWsp = prices.discountedWsp,
            peerMedianPct = median.peerMedianPct,
        ) ?: return null

        val optionMarginPct = evaluation.optionMargin.movePointRight(PERCENT_DECIMAL_SHIFT)
        val categoryMedianMarginPct = evaluation.categoryMedianMargin.movePointRight(PERCENT_DECIMAL_SHIFT)
        val displayedMarginPct = optionMarginPct.toWholePercent()
        val displayedMedianPct = categoryMedianMarginPct.toWholePercent()
        val displayedGapPts = displayedMarginPct - displayedMedianPct
        val peerLevel = median.toPeerLevel()
        val displayedCategoryName = categoryNames.localizedName(peerCategoryPath(request.categoryPath, peerLevel))
            ?: median.peerCategoryName

        val copyArgs = mapOf(
            "marginPct" to displayedMarginPct,
            "gapPts" to displayedGapPts,
            "categoryName" to displayedCategoryName,
            "medianPct" to displayedMedianPct,
        )

        return PdpMarginFlag(
            bannerText = stringTranslator.get("product_page.margin_flag.banner", copyArgs),
            tooltipText = RichText(
                segments = listOf(RichTextSegment(content = stringTranslator.get(tooltipKey(request), copyArgs))),
            ),
            optionMarginPct = optionMarginPct.toDouble(),
            categoryMedianMarginPct = categoryMedianMarginPct.toDouble(),
            marginGapPts = (optionMarginPct - categoryMedianMarginPct).toDouble(),
            categoryName = median.peerCategoryName,
            peerLevel = peerLevel,
        )
    }

    private fun failed(reason: GoodMarginFlagFailureMetric.Reason): PdpMarginFlag? {
        GoodMarginFlagFailureMetric.record(reason)
        return null
    }

    private fun tooltipKey(request: GoodMarginFlagRequest): String {
        val verifications = verifiedExternalPriceFetcher.fetch(listOf(request.optionToken))[request.optionToken].orEmpty()
        val badge = VerifiedPriceBadgeResolver.resolve(verifications)
        return if (badge?.isMsrpVerified == true) {
            "product_page.margin_flag.tooltip.verified"
        } else {
            "product_page.margin_flag.tooltip.estimated"
        }
    }

    private fun peerCategoryPath(c3CategoryPath: String, peerLevel: PdpMarginFlag.PeerLevel): String {
        return if (peerLevel == PdpMarginFlag.PeerLevel.C2) {
            c3CategoryPath.substringBeforeLast(PATH_IDENTIFIER_DELIMITER)
        } else {
            c3CategoryPath
        }
    }

    private fun BigDecimal.toWholePercent(): Int = setScale(0, RoundingMode.HALF_UP).toInt()

    private fun GoodMarginFlagCategoryMedian.toPeerLevel(): PdpMarginFlag.PeerLevel {
        return when (peerLevel.uppercase()) {
            "C3" -> PdpMarginFlag.PeerLevel.C3
            "C2" -> PdpMarginFlag.PeerLevel.C2
            else -> PdpMarginFlag.PeerLevel.PEER_LEVEL_UNKNOWN
        }
    }
}
