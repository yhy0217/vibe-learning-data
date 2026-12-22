package com.faire.recommendations.search_terms

import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.recommendations.data_providers.HubSearchTermsDynamoBackedDataProvider
import com.faire.recommendations.recommenders.search_terms.BrowseSearchTermDataFetcher
import com.faire.recommendations.recommenders.search_terms.SearchTerm
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

class RealBrowseSearchTermDataFetcher(
    private val hubSearchTermsDynamoBackedDataProvider: HubSearchTermsDynamoBackedDataProvider,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val theme: String,
) : BrowseSearchTermDataFetcher {
    override fun fetchDataSource(
        @Suppress("unused") sourceName: String,
    ): List<SearchTerm> {
        val localeTheme = "${localeKeyProvider.get().toLocaleId()}|$theme"
        return hubSearchTermsDynamoBackedDataProvider.query(listOf(localeTheme))[localeTheme]
            ?.sortedBy { it.rank }
            ?: listOf()
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val hubSearchTermsDynamoBackedDataProvider: HubSearchTermsDynamoBackedDataProvider,
        @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    ) : BrowseSearchTermDataFetcher.Factory {
        override fun create(
            audience: Unit,
            data: BrowseSearchTermDataFetcher.BrowseSearchTermFetcherData,
        ): BrowseSearchTermDataFetcher {
            return RealBrowseSearchTermDataFetcher(hubSearchTermsDynamoBackedDataProvider, localeKeyProvider, data.theme)
        }
    }
}
