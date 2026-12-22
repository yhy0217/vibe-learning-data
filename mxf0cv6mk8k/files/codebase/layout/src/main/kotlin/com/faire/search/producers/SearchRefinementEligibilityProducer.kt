package com.faire.search.producers

import com.faire.core.session.CurrentUser
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class SearchRefinementEligibilityProducer @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {

    @Produces
    fun produces(
        sessionData: SessionData?,
        pageNumber: Long,
        resultType: SearchPageResultType,
        referrerType: SearchRequestReferrerType?,
        processQueryTextResponse: ProcessQueryTextResponse,
    ): Boolean {
        if (pageNumber != 1L) return false
        if (resultType == SearchPageResultType.BRAND_RESULTS) return false
        if (referrerType == SearchRequestReferrerType.SUGGESTIONS_SEARCH_REFINEMENT_TILES) return false
        if (RetailerSessionData.fromSessionData(sessionData) == null) return false
        if (processQueryTextResponse.rawQueryText?.trim().isNullOrBlank()) return false
        if (localeKeyProvider.get().language != Language.ENG) return false
        return true
    }
}
