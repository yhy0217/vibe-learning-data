package com.faire.search.events

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.SingleEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022
import com.faire.layout.search.SearchMissionEmailCandidateJob
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider
import com.faire.search.events.SearchMissionsDynamoChangeEventOutcomeMetric.Labels.OUTCOME
import com.faire.search.events.SearchMissionsDynamoChangeEventOutcomeMetric.Outcome
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

private const val PARTITION_KEY = "retailer_token"

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class SearchMissionsDynamoChangeEventConsumer @Inject internal constructor(
    private val settings: Settings,
    private val searchMissionsDynamoBackedDataProvider: SearchMissionsDynamoBackedDataProvider,
    private val searchMissionEmailCandidatesDynamoDataProvider: SearchMissionEmailCandidatesDynamoDataProvider,
    private val jobPublisher: JobPublisher,
) : SingleEventConsumer<SearchMissionsDynamoChangeEvent> {

    override fun consume(event: SearchMissionsDynamoChangeEvent) {
        val retailerTokenValue = event.dynamodb.keys[PARTITION_KEY]?.s
        if (retailerTokenValue == null) {
            logger.warn("SearchMissionsDynamoChangeEventConsumer: missing $PARTITION_KEY in event keys")
            return
        }

        val retailerToken = retailerTokenValue.toToken<RETAILER>()

        if (!settings.get(retailerToken, ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415)) return

        searchMissionsDynamoBackedDataProvider.invalidateCache(retailerToken)

        try {
            val outcome = publishEmailCandidateJobIfNeeded(retailerToken, event)
            SearchMissionsDynamoChangeEventOutcomeMetric.increment(OUTCOME withValue outcome)
        } catch (e: Exception) {
            logger.error(
                throwable = e,
                message = "SearchMissionsDynamoChangeEventConsumer: email candidate path failed",
                metadata = mapOf("retailerToken" to retailerToken.toString()),
            )
            SearchMissionsDynamoChangeEventOutcomeMetric.increment(OUTCOME withValue Outcome.EMAIL_PATH_FAILED)
        }
    }

    private fun publishEmailCandidateJobIfNeeded(
        retailerToken: Token<RETAILER>,
        event: SearchMissionsDynamoChangeEvent,
    ): Outcome {
        if (!settings.get(retailerToken, ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022)) {
            return Outcome.EVENT_SKIPPED_SETTING_OFF
        }

        // Most stream events (e.g. TTL refreshes) leave the mission set untouched, so check the stream
        // images before paying for a Dynamo read and a log line.
        val oldImageMissionTokens = SearchMissionsDynamoBackedDataProvider.parseMissionTokens(event.dynamodb.oldImage)
        val newImageMissionTokens = SearchMissionsDynamoBackedDataProvider.parseMissionTokens(event.dynamodb.newImage)
        if (newImageMissionTokens == oldImageMissionTokens) return Outcome.EVENT_SKIPPED_UNCHANGED

        val missions = searchMissionsDynamoBackedDataProvider.getMissions(retailerToken)
        logger.info(
            message = "SearchMissionsDynamoChangeEventConsumer: mission set changed for retailer",
            metadata = mapOf(
                "retailerToken" to retailerToken.toString(),
                "missionCount" to missions.size.toString(),
                "missionTokens" to missions.map { it.missionToken }.toString(),
            ),
        )

        val missionTokensWithoutCandidates = missions.mapToSet { it.missionToken } -
            searchMissionEmailCandidatesDynamoDataProvider.getExistingMissionTokens(retailerToken)
        if (missionTokensWithoutCandidates.isEmpty()) return Outcome.EVENT_SKIPPED_NO_NEW_MISSIONS

        jobPublisher.publish(SearchMissionEmailCandidateJob(retailerToken))
        return Outcome.JOB_PUBLISHED
    }
}
