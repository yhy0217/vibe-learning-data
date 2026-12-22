package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.address.toPriceRegion
import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries.MispricingIssueStatusRow
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.EgregiousFilter
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.product.PriceRegion
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private val EDITOR_LIST_STATUSES = listOf(
    ProductUniverseProductOptionPriceStatus.PENDING,
    ProductUniverseProductOptionPriceStatus.REJECTED,
    ProductUniverseProductOptionPriceStatus.RESOLVED,
    ProductUniverseProductOptionPriceStatus.APPEALED,
)

@TagProductArea(ProductArea.PRICING_PARITY)
internal object MispricingEditorIssueCountsLoader {
    fun priceRegionOf(geoConstraint: GeoConstraint): PriceRegion = try {
        geoConstraint.toPriceRegion()
    } catch (e: IllegalArgumentException) {
        throw badRequest(message = "country or countryGroup is not a pricing market.", debugMessage = e.message)
    }

    fun load(
        session: ReadSession,
        brandToken: Token<BRAND>,
        priceRegion: PriceRegion,
        currency: CurrencyUnit,
        issueType: ProductUniverseProductOptionPriceIssueType?,
        capturedAtCutoff: DateTime,
        enforcementEnabled: Boolean,
        lowMarginThresholdPercent: Int,
    ): MispricingEditorIssueCounts {
        val rows = ProductUniverseProductOptionPriceQueries.findLatestStatusRowPerOptionByBrandStatuses(
            session = session,
            brandToken = brandToken,
            capturedAtCutoff = capturedAtCutoff,
            statuses = EDITOR_LIST_STATUSES,
            egregiousQueryMode = EgregiousFilter.BOTH.toEgregiousQueryMode(enforcementEnabled),
            issueType = issueType,
            currency = currency,
        )
        val lowMarginProductCount = ProductOptionPriceQueries.findActivePricesByProductOptionTokensAndPriceRegion(
            session = session,
            productOptionTokens = rows.mapToSet { it.productOptionToken },
            priceRegion = priceRegion,
        ).filter { price ->
            MispricingLowMarginClassifier.isLowMargin(
                retailPriceCents = price.retailPriceCents,
                wholesalePriceCents = price.wholesalePriceCents,
                thresholdPercent = lowMarginThresholdPercent,
            )
        }.mapToSet { it.productToken }.size.toLong()

        val resolvedRows = rows.filter { it.status == ProductUniverseProductOptionPriceStatus.RESOLVED }
        return MispricingEditorIssueCounts(
            requiredProductCount = rows.countProducts {
                it.status == ProductUniverseProductOptionPriceStatus.PENDING && it.isEgregious == true
            },
            atRiskProductCount = rows.countProducts {
                it.status == ProductUniverseProductOptionPriceStatus.PENDING && it.isEgregious != true
            },
            inReviewProductCount = rows.countProducts { it.status == ProductUniverseProductOptionPriceStatus.APPEALED },
            declinedProductCount = rows.countProducts { it.status == ProductUniverseProductOptionPriceStatus.REJECTED },
            resolvedProductCount = resolvedRows.mapToSet { it.productToken }.size.toLong(),
            latestResolvedAt = resolvedRows.asSequence().mapNotNull { it.statusChangedAt }.maxOrNull(),
            lowMarginProductCount = lowMarginProductCount,
        )
    }

    private fun List<MispricingIssueStatusRow>.countProducts(predicate: (MispricingIssueStatusRow) -> Boolean): Long =
        filter(predicate).mapToSet { it.productToken }.size.toLong()
}

internal data class MispricingEditorIssueCounts(
    val requiredProductCount: Long,
    val atRiskProductCount: Long,
    val inReviewProductCount: Long,
    val declinedProductCount: Long,
    val resolvedProductCount: Long,
    val latestResolvedAt: DateTime?,
    val lowMarginProductCount: Long,
)
