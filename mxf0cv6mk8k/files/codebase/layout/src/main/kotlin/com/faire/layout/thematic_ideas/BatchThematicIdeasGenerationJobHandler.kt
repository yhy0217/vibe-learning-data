package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.recommendations.isF30dRetailer
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val ACTIVITY_WINDOW_HOURS = 24

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class BatchThematicIdeasGenerationJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val thematicIdeasJobPublisher: ThematicIdeasJobPublisher,
    private val settings: Settings,
    private val generationDataBuilder: ThematicIdeasGenerationDataBuilder,
    private val retailerEligibilityResolver: ThematicIdeasRetailerEligibilityResolver,
) : JobHandler<BatchThematicIdeasGenerationJob> {
    override fun handle(job: BatchThematicIdeasGenerationJob): JobRun {
        val currentTime = clock.currentDateTime()
        val f30dCandidates = findF30dCandidates(currentTime)
        val openingSoonCandidates = transactor.callReplicaReadOnly { session ->
            RetailerQueries.findOpeningSoonTokens(
                session,
                signedUpSince = currentTime.minusMonths(
                    ThematicIdeasGenerationDataBuilder.OPENING_SOON_SIGNUP_WINDOW_MONTHS,
                ),
            )
        }
        val activeRetailerTokens = (f30dCandidates + openingSoonCandidates)
            .chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE)
            .flatMapTo(mutableSetOf()) { chunk ->
                transactor.callReplicaReadOnly { session ->
                    RetailerQueries.filterActiveSince(session, chunk, currentTime.minusHours(ACTIVITY_WINDOW_HOURS))
                }
            }
        val activeOpeningSoonTokens = openingSoonCandidates intersect activeRetailerTokens
        val eligibleRetailerTokens = retailerEligibilityResolver.filterEligible(activeRetailerTokens)
            .filterTo(mutableSetOf()) { retailerToken ->
                settings.get(retailerToken, ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER)
            }
        if (eligibleRetailerTokens.isEmpty()) return JobRun.done()

        val generationDataByRetailer = generationDataBuilder.build(eligibleRetailerTokens, activeOpeningSoonTokens)

        thematicIdeasJobPublisher.publishStaggered(generationDataByRetailer)
        return JobRun.done()
    }

    // Each chunk runs in its own short transaction so a CockroachDB restart only repeats one chunk, not the whole scan.
    private fun findF30dCandidates(currentTime: DateTime): Set<Token<RETAILER>> {
        val candidates = mutableSetOf<Token<RETAILER>>()
        var after: Token<RETAILER>? = null
        do {
            val chunk = transactor.callReplicaReadOnly { session ->
                RetailerQueries.findRetailerFirstOrderDatesAfter(session, after)
            }
            chunk.filter { (_, firstOrderAt) -> isF30dRetailer(currentTime.millis, firstOrderAt) }
                .mapTo(candidates) { it.first }
            after = chunk.lastOrNull()?.first
        } while (after != null)
        return candidates
    }
}
