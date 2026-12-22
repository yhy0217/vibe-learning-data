package com.faire.layout.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.Clock
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionResolver @Inject constructor(
    private val searchMissionsDynamoBackedDataProvider: SearchMissionsDynamoBackedDataProvider,
    private val searchMissionEmailCandidatesDynamoDataProvider: SearchMissionEmailCandidatesDynamoDataProvider,
    private val clock: Clock,
) {
    fun resolve(retailerSessionData: RetailerSessionData, missionToken: String): SearchMission? {
        val retailerToken = retailerSessionData.retailerToken
        val liveMission = searchMissionsDynamoBackedDataProvider.getMission(retailerToken, missionToken)
        if (liveMission != null) return liveMission

        val candidate = searchMissionEmailCandidatesDynamoDataProvider.get(retailerToken, missionToken)
            ?.takeIf { it.isLive(clock.currentInstant()) }
            ?: return null
        return SearchMission(
            missionToken = candidate.missionToken,
            missionSummary = candidate.missionSummary,
            productToken = "",
            basisQueries = candidate.basisQueries,
            newQueries = candidate.newQueries,
        )
    }
}
