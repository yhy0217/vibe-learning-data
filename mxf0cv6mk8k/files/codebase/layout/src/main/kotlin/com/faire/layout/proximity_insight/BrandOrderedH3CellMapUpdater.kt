package com.faire.layout.proximity_insight

import com.faire.address.UberH3Index
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandOrderProximityInsightRow
import com.faire.persistence.ReadSession
import com.faire.proximity_insight.BrandOrderedH3CellWriter
import com.faire.proximity_insight.BrandPageProximityInsightSetting.PROXIMITY_INSIGHT_RETENTION_HORIZON_MONTHS
import com.faire.proximity_insight.RetailerStorefrontCells
import com.faire.proximity_insight.StorefrontH3CellResolver
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandOrderedH3CellMapUpdater @Inject constructor(
    private val settings: Settings,
    private val storefrontH3CellResolver: StorefrontH3CellResolver,
    private val brandOrderedH3CellWriter: BrandOrderedH3CellWriter,
) {
    fun recordQualifyingOrders(brandOrders: Collection<BrandOrderProximityInsightRow>) {
        val qualifyingOrders = brandOrders.filter { it.qualifiesForBrandMap() }
        if (qualifyingOrders.isEmpty()) return

        val retentionHorizonMonths = settings.get(PROXIMITY_INSIGHT_RETENTION_HORIZON_MONTHS)
        if (retentionHorizonMonths <= 0) return

        val cellsByRetailerToken = resolveStorefrontCells(qualifyingOrders.mapToSet { it.retailerToken })
        val cellsToLastOrderedAtByBrandToken = mutableMapOf<Token<BRAND>, MutableMap<UberH3Index, DateTime>>()
        for (brandOrder in qualifyingOrders) {
            val cells = cellsByRetailerToken[brandOrder.retailerToken]?.cells ?: continue
            val brandWrites = cellsToLastOrderedAtByBrandToken.getOrPut(brandOrder.brandToken) { mutableMapOf() }
            for (cell in cells) {
                val existing = brandWrites[cell]
                if (existing == null || brandOrder.sourceCreatedAt.isAfter(existing)) {
                    brandWrites[cell] = brandOrder.sourceCreatedAt
                }
            }
        }

        brandOrderedH3CellWriter.upsertCells(
            cellsToLastOrderedAtByBrandToken = cellsToLastOrderedAtByBrandToken,
            retentionHorizonMonths = retentionHorizonMonths,
        )
    }

    private fun resolveStorefrontCells(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, RetailerStorefrontCells> {
        return buildMap {
            for (chunk in retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE)) {
                putAll(storefrontH3CellResolver.resolveCells(chunk.toSet()))
            }
        }
    }
}
