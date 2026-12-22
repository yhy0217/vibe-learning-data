package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TopSearchesForRetailer @Inject constructor(
    private val frequentRecentSearchesDynamoBackedDataProvider: FrequentRecentSearchesDynamoBackedDataProvider,
) {
    fun getFrequentAndRecentSearches(retailerToken: Token<TokenType.RETAILER>): List<String> {
        return frequentRecentSearchesDynamoBackedDataProvider.getRecentAndFrequentSearches(retailerToken)
    }
}
