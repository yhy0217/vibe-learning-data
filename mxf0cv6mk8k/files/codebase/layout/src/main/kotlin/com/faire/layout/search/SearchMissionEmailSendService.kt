package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate
import com.faire.settings.Settings
import com.faire.vendor.amazon.dynamodb.DynamoDBConditionalCheckFailedException
import com.faire.vendor.braze.client_data.SearchMissionEmailMissionData
import com.faire.vendor.braze.client_data.SearchMissionsEmailData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private const val MAX_MISSIONS_PER_EMAIL = 3
private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.SEARCH))

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionEmailSendService @Inject constructor(
    private val searchMissionEmailCandidatesDynamoDataProvider: SearchMissionEmailCandidatesDynamoDataProvider,
    private val searchMissionEmailProductResolver: SearchMissionEmailProductResolver,
    private val searchMissionsEmailBrazeEventSender: SearchMissionsEmailBrazeEventSender,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val settings: Settings,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val clock: Clock,
) {
    fun send(retailerToken: Token<RETAILER>, candidates: List<SearchMissionEmailCandidate>) {
        if (candidates.isEmpty()) return
        if (!settings.get(retailerToken, ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117)) return

        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken)
        if (retailer == null || retailer.blacklisted == true) return

        val missions = mutableListOf<Pair<SearchMissionEmailCandidate, SearchMissionEmailMissionData>>()
        for (candidate in candidates) {
            if (missions.size == MAX_MISSIONS_PER_EMAIL) break
            val products = searchMissionEmailProductResolver.resolveBuyableProducts(
                retailerToken = retailerToken,
                productTokens = candidate.productTokens,
                retailerCountryCode = retailer.countryCode,
            )
            if (products.isEmpty()) {
                searchMissionEmailCandidatesDynamoDataProvider.updateStatusIfPending(
                    candidate = candidate,
                    status = SearchMissionEmailCandidate.Status.SKIPPED,
                    sentAt = null,
                )
                continue
            }
            missions += candidate to SearchMissionEmailMissionData(
                token = candidate.missionToken,
                summary = candidate.missionSummary,
                basisQueries = candidate.basisQueries,
                missionUrl = missionUrl(candidate.missionToken),
                products = products,
            )
        }
        if (missions.isEmpty()) return

        val sentAt = clock.currentInstant()
        val claimedMissions = mutableListOf<Pair<SearchMissionEmailCandidate, SearchMissionEmailMissionData>>()
        val enqueueResult = try {
            for (mission in missions) {
                claimedMissions += mission
                try {
                    searchMissionEmailCandidatesDynamoDataProvider.updateStatusIfPending(
                        candidate = mission.first,
                        status = SearchMissionEmailCandidate.Status.SENT,
                        sentAt = sentAt,
                    )
                } catch (e: DynamoDBConditionalCheckFailedException) {
                    claimedMissions.removeLast()
                    throw e
                }
            }
            searchMissionsEmailBrazeEventSender.compileAndSendForRetailer(
                retailerToken = retailerToken,
                eventParameters = SearchMissionsEmailEventParameters(
                    SearchMissionsEmailData(
                        missions = claimedMissions.map { it.second },
                        retailerCurrency = retailer.currencyCode ?: "USD",
                    ),
                ),
            )
        } catch (e: Exception) {
            releaseClaims(claimedMissions, sentAt)
            throw e
        }
        if (enqueueResult != BrazeEnqueueResult.ENQUEUED) {
            slowLogger.warn(
                key = "search-mission-email-not-enqueued",
                messageSupplier = { "Search missions email was not enqueued" },
            ) {
                mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) +
                    CustomLogDetails.metadata("result" to enqueueResult.name)
            }
            releaseClaims(claimedMissions, sentAt)
        }
    }

    private fun releaseClaims(
        claimedMissions: List<Pair<SearchMissionEmailCandidate, SearchMissionEmailMissionData>>,
        sentAt: Instant,
    ) {
        for ((candidate, _) in claimedMissions) {
            searchMissionEmailCandidatesDynamoDataProvider.releaseClaim(candidate = candidate, sentAt = sentAt)
        }
    }

    private fun missionUrl(missionToken: String): String {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = false).baseUrl().newBuilder()
            .addPathSegment("search")
            .addQueryParameter("mission", missionToken)
            .build()
            .toString()
    }
}
