package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MissionSearchQueryProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        mission: SearchMission,
        sessionData: SessionData?,
    ): List<MissionSearchQuery> {
        val retailerSessionData = sessionData?.let { RetailerSessionData.fromSessionData(it) }
            ?: return listOf()
        return MissionSearchQuery.forMission(mission = mission, retailerToken = retailerSessionData.retailerToken)
    }

    companion object {
        internal const val MAX_MISSION_QUERIES = 5
    }
}

data class MissionSearchQuery(
    val query: String,
    val missionToken: String,
    val missionSummary: String,
    val basisQueries: List<String>,
    /** Set on the user-facing results-page path; null on the cache-refresh path. */
    val retailerToken: Token<RETAILER>? = null,
    val retrievalTopKOverride: Int? = null,
) {
    companion object {
        internal fun forMission(
            mission: SearchMission,
            retailerToken: Token<RETAILER>,
            retrievalTopKOverride: Int? = null,
        ): List<MissionSearchQuery> = mission.newQueries.map { query ->
            MissionSearchQuery(
                query = query,
                missionToken = mission.missionToken,
                missionSummary = mission.missionSummary,
                basisQueries = mission.basisQueries,
                retailerToken = retailerToken,
                retrievalTopKOverride = retrievalTopKOverride,
            )
        }
    }
}
