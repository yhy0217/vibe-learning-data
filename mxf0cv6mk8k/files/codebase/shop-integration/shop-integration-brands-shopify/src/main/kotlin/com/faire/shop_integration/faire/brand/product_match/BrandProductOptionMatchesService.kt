package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandProductOptionMatchesService @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getMatches(
        pageNumber: Long,
        pageSize: Long,
        brandLinkId: Id<DbBrandLink>,
        state: StateCategory?,
        query: String?,
        brandOrderToken: Token<BRAND_ORDER>?,
        includeDeletedOptions: Boolean,
        unlinkedIncludesIgnored: Boolean,
    ): GetMatchesResult {
        return transactor.callPrimaryReadOnly { session ->
            val matchResults = BrandProductOptionMatchSearchQueries.getPaginatedOptionMatches(
                session = session,
                brandLinkId = brandLinkId,
                pageNumber = pageNumber.toInt(),
                pageSize = pageSize.toInt(),
                state = state,
                query = query,
                brandOrderToken = brandOrderToken,
                includeDeletedOptions = includeDeletedOptions,
                unlinkedIncludesIgnored = unlinkedIncludesIgnored,
            )

            val totalResultsByState = BrandProductOptionMatchSearchQueries.getCountsByRequestState(
                session = session,
                brandLinkId = brandLinkId,
                query = query,
                brandOrderToken = brandOrderToken,
                includeDeletedOptions = includeDeletedOptions,
                unlinkedIncludesIgnored = unlinkedIncludesIgnored,
            )
            GetMatchesResult(
                matches = matchResults.results.map { detailsFromMatch(session, it) },
                totalResults = matchResults.totalCount,
                totalResultsByState = totalResultsByState,
            )
        }
    }

    private fun detailsFromMatch(
        session: ReadSession,
        dbMatch: DbBrandProductOptionMatch,
    ): BrandProductOptionMatchDetails {
        val unsyncedBrandOrderTokens = if (dbMatch.match_status == MatchStatus.UNMATCHED) {
            FaireBrandOrderQueries.findUnsyncedTokensByFaireOptionToken(session, dbMatch.faireProductOptionToken)
        } else {
            listOf()
        }

        val dbMatchedPosProductOption = if (dbMatch.match_status == MatchStatus.UNMATCHED) {
            null
        } else {
            dbMatch.pos_product_option?.toRetailerPosItemVariationSummary(isAlreadyMatched = true)
        }
        return BrandProductOptionMatchDetails(
            match = dbMatch.toBrandProductOptionMatch(),
            pos_product_option = dbMatchedPosProductOption,
            match_status = dbMatch.match_status,
            match_source = dbMatch.match_source,
            unsynced_brand_order_tokens = unsyncedBrandOrderTokens.map { it.forCustomer() },
        )
    }
}

internal class GetMatchesResult(
    val matches: List<BrandProductOptionMatchDetails>,
    val totalResults: Long,
    val totalResultsByState: Map<StateCategory, Long>,
)
