package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.persistence.Id
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.link.brand.preorder_sync.FaireOptionPreorderDatesReader
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOptionFields
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal object OrphanedVariantImportOptionMatchResolver {
    data class ExistingMatch(
        val faireOptionToken: Token<PRODUCT_OPTION>,
        val matchStatus: MatchStatus,
        val matchSource: BrandMatchSource?,
        val posProductOptionId: Id<DbPosProductOption>?,
    )

    fun canMatch(
        existingMatchStatus: MatchStatus?,
        existingMatchSource: BrandMatchSource?,
        existingPosProductOptionId: Id<DbPosProductOption>?,
    ): Boolean {
        if (existingMatchStatus == null) {
            return true
        }

        return existingMatchStatus == MatchStatus.UNMATCHED &&
            existingMatchSource != BrandMatchSource.MANUAL &&
            existingPosProductOptionId == null
    }

    fun stillMatchable(
        orphanedFaireOptionTokensByPosOptionId: Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>>,
        existingMatches: List<ExistingMatch>,
    ): Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>> {
        val existingMatchesByFaireOptionToken = existingMatches.associateBy { it.faireOptionToken }
        val matchedPosProductOptionIds = existingMatches
            .filter { it.matchStatus == MatchStatus.MATCHED }
            .mapNotNullToSet { it.posProductOptionId }
        return orphanedFaireOptionTokensByPosOptionId.filter { (posProductOptionId, faireOptionToken) ->
            val existingMatch = existingMatchesByFaireOptionToken[faireOptionToken]
            posProductOptionId !in matchedPosProductOptionIds &&
                canMatch(
                    existingMatchStatus = existingMatch?.matchStatus,
                    existingMatchSource = existingMatch?.matchSource,
                    existingPosProductOptionId = existingMatch?.posProductOptionId,
                )
        }
    }

    fun createdWithPreorderFields(
        orphanedFaireOptionTokensByPosOptionId: Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>>,
        faireOptions: List<InternalProductOption>,
    ): Set<Id<DbPosProductOption>> {
        val preorderFaireOptionTokens = faireOptions
            .filter { it.orderabilityType == OrderabilityType.PREORDER }
            .mapNotNullToSet { it.token?.toToken<PRODUCT_OPTION>() }
        return orphanedFaireOptionTokensByPosOptionId.filterValues { it in preorderFaireOptionTokens }.keys
    }

    fun preorderOptionsWithStaleDates(
        orphanedFaireOptionTokensByPosOptionId: Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>>,
        faireOptions: List<InternalProductOption>,
        currentPreorderFieldsByPosOptionId: Map<Id<DbPosProductOption>, PreorderOptionFields>,
    ): Set<Token<PRODUCT_OPTION>> {
        val faireOptionsByToken = faireOptions
            .mapNotNull { faireOption -> faireOption.token?.let { it.toToken<PRODUCT_OPTION>() to faireOption } }
            .toMap()
        return orphanedFaireOptionTokensByPosOptionId.entries.mapNotNullToSet { (posProductOptionId, faireOptionToken) ->
            val faireDates = faireOptionsByToken[faireOptionToken]?.let { FaireOptionPreorderDatesReader.read(it) }
            val currentDates = currentPreorderFieldsByPosOptionId[posProductOptionId]
                ?.let { FaireOptionPreorderDatesReader.read(it.toInternalProductOption()) }
            faireOptionToken.takeIf { faireDates != null && currentDates != null && faireDates != currentDates }
        }
    }

    private fun PreorderOptionFields.toInternalProductOption(): InternalProductOption {
        return InternalProductOption(
            orderabilityType = orderabilityType,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            stopSellingAt = stopSellingAt,
        )
    }
}
