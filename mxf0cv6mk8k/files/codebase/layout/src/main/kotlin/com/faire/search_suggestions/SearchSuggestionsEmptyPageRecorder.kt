package com.faire.search_suggestions

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbRetailerBrandVisitTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.search.QuerySuggestionsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchSuggestionsEmptyPageRecorder @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val querySuggestionsClient: QuerySuggestionsClient,
) {
    fun dismissVisitedBrand(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ) {
        transactor.callPrimary { session ->
            val dbRetailerBrandVisit = session.createYawnCriteria(DbRetailerBrandVisitTable) { retailerBrandVisit ->
                addEq(retailerBrandVisit.cid.retailerToken, retailerToken)
                addEq(retailerBrandVisit.cid.brandToken, brandToken)
            }.uniqueResult()!!

            dbRetailerBrandVisit.lastDismissedAt = clock.currentDateTime()
            session.update(dbRetailerBrandVisit)
        }
    }

    fun dismissRecentSearch(searchTerm: String) {
        querySuggestionsClient.dismissRetailerRecentSearchTerm(searchTerm)
    }
}
