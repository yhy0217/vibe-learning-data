package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEventSourceResolver.resolveForBrazeJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRICING_PARITY)
internal data class MsrpEnforcementProductsDownrankedEventParameters(
    val brandToken: Token<BRAND>,
    val egregiousPendingIssuesCount: Long,
    val nonEgregiousPendingIssuesCount: Long,
    val resolutionDueAt: Long,
    // Nullable so Gson can deserialize jobs enqueued before this field existed; apply
    // [resolveForBrazeJob] at the use site because Gson ignores Kotlin defaults.
    val source: ProductUniverseProductOptionPriceSource? = null,
) : BrazeEventParameters

internal fun MsrpEnforcementBrandEmailData.toProductsDownrankedEventParameters():
    MsrpEnforcementProductsDownrankedEventParameters {
    return MsrpEnforcementProductsDownrankedEventParameters(
        brandToken = brandToken,
        egregiousPendingIssuesCount = egregiousPendingIssuesCount,
        nonEgregiousPendingIssuesCount = nonEgregiousPendingIssuesCount,
        resolutionDueAt = resolutionDueAt,
        source = source,
    )
}

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementProductsDownrankedBrazeEventSender @Inject constructor() :
    BrazeEventSender<MsrpEnforcementProductsDownrankedEventParameters>() {

    override fun compile(eventParameters: MsrpEnforcementProductsDownrankedEventParameters): BrazeCompilationResult {
        return MsrpEnforcementBrazeEventCompilers.compile(eventParameters.toEmailData())
    }

    private fun MsrpEnforcementProductsDownrankedEventParameters.toEmailData(): MsrpEnforcementBrandEmailData {
        return MsrpEnforcementBrandEmailData(
            brandToken = brandToken,
            egregiousPendingIssuesCount = egregiousPendingIssuesCount,
            nonEgregiousPendingIssuesCount = nonEgregiousPendingIssuesCount,
            resolutionDueAt = resolutionDueAt,
            source = resolveForBrazeJob(source),
        )
    }
}
