package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.search.SearchMissionEmailCandidateOutcomeMetric.Labels.OUTCOME
import com.faire.layout.search.SearchMissionEmailCandidateOutcomeMetric.Outcome
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.search.MissionProductBlender
import com.faire.search.producers.MissionExecutionProducerGraph
import com.faire.search.producers.MissionSearchQuery
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val SEARCH_MISSION_EMAIL_RETRIEVAL_TOP_K = 100
private val CANDIDATE_TTL = Duration.ofDays(7)

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.SEARCH))

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionEmailCandidateJobHandler @Inject constructor(
    private val searchMissionsDynamoBackedDataProvider: SearchMissionsDynamoBackedDataProvider,
    private val searchMissionEmailCandidatesDynamoDataProvider: SearchMissionEmailCandidatesDynamoDataProvider,
    private val missionExecutionProducerGraph: MissionExecutionProducerGraph,
    private val searchMissionEmailSendService: SearchMissionEmailSendService,
    private val clock: Clock,
) : JobHandler<SearchMissionEmailCandidateJob> {

    override fun handle(job: SearchMissionEmailCandidateJob): JobRun {
        val retailerToken = job.retailerToken()
        searchMissionsDynamoBackedDataProvider.invalidateCache(retailerToken)
        val currentMissions = searchMissionsDynamoBackedDataProvider.getMissions(retailerToken)
        val existingCandidates = searchMissionEmailCandidatesDynamoDataProvider.getCandidates(retailerToken)
        val existingMissionTokens = existingCandidates.mapToSet { it.missionToken }
        val now = clock.currentInstant()
        val currentMissionTokens = currentMissions.mapToSet { it.missionToken }
        val (pendingCandidates, staleCandidates) = existingCandidates
            .filter { it.status == SearchMissionEmailCandidate.Status.PENDING && it.isLive(now) }
            .sortedBy { it.computedAt }
            .partition { it.missionToken in currentMissionTokens }
        for (candidate in staleCandidates) {
            searchMissionEmailCandidatesDynamoDataProvider.updateStatusIfPending(
                candidate = candidate,
                status = SearchMissionEmailCandidate.Status.SKIPPED,
                sentAt = null,
            )
        }
        val missions = currentMissions.filter { it.missionToken !in existingMissionTokens }
        if (missions.isEmpty() && pendingCandidates.isEmpty()) {
            return JobRun.skip("No new or pending missions for $retailerToken")
        }

        var searchRpcs = 0L
        val writtenCandidates = mutableListOf<SearchMissionEmailCandidate>()
        val failure = missions.firstNotNullOfOrNull { mission ->
            searchRpcs += mission.newQueries.size
            writeCandidate(retailerToken, mission, writtenCandidates)
        }
        SearchMissionEmailCandidateSearchRpcsMetric.record(searchRpcs)
        if (failure != null) return JobRun.retry(failure)

        searchMissionEmailSendService.send(retailerToken, pendingCandidates + writtenCandidates)
        return JobRun.done()
    }

    private fun writeCandidate(
        retailerToken: Token<RETAILER>,
        mission: SearchMission,
        writtenCandidates: MutableList<SearchMissionEmailCandidate>,
    ): Throwable? {
        val results = try {
            missionExecutionProducerGraph.produce(
                missionSearchQueries = MissionSearchQuery.forMission(
                    mission = mission,
                    retailerToken = retailerToken,
                    retrievalTopKOverride = SEARCH_MISSION_EMAIL_RETRIEVAL_TOP_K,
                ),
                filterKeys = listOf(),
                dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest(),
            )
        } catch (e: Exception) {
            return recordFailure(e, Outcome.CANDIDATE_SEARCH_FAILED, retailerToken, mission)
        }
        val productTokens = MissionProductBlender.blend(results, useCalibratedScores = true)
            .mapNotNull { (product, _) -> product.token }
            .take(SearchMissionEmailCandidate.MAX_PRODUCT_TOKENS)
        if (productTokens.isEmpty()) {
            SearchMissionEmailCandidateOutcomeMetric.increment(OUTCOME withValue Outcome.CANDIDATE_SKIPPED_EMPTY)
            return null
        }

        val now = clock.currentInstant()
        val candidate = SearchMissionEmailCandidate(
            retailerToken = retailerToken,
            missionToken = mission.missionToken,
            missionSummary = mission.missionSummary,
            basisQueries = mission.basisQueries,
            newQueries = mission.newQueries,
            productTokens = productTokens,
            computedAt = now,
            status = SearchMissionEmailCandidate.Status.PENDING,
            sentAt = null,
            expirationAfter = now.plus(CANDIDATE_TTL),
        )
        val written = try {
            searchMissionEmailCandidatesDynamoDataProvider.putIfAbsent(candidate)
        } catch (e: Exception) {
            return recordFailure(e, Outcome.CANDIDATE_WRITE_FAILED, retailerToken, mission)
        }
        if (written) writtenCandidates += candidate
        val outcome = if (written) Outcome.CANDIDATE_WRITTEN else Outcome.CANDIDATE_SKIPPED_DUPLICATE
        SearchMissionEmailCandidateOutcomeMetric.increment(OUTCOME withValue outcome)
        return null
    }

    private fun recordFailure(
        throwable: Exception,
        outcome: Outcome,
        retailerToken: Token<RETAILER>,
        mission: SearchMission,
    ): Exception {
        slowLogger.warn(
            key = "search-mission-email-candidate-${outcome.name.lowercase()}",
            throwable = throwable,
            messageSupplier = { "Search mission email candidate failed with $outcome" },
        ) {
            mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) +
                CustomLogDetails.metadata("missionToken" to mission.missionToken)
        }
        SearchMissionEmailCandidateOutcomeMetric.increment(OUTCOME withValue outcome)
        return throwable
    }
}
