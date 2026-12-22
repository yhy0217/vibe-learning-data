package com.faire.layout.thematic_ideas

import app.cash.backfila.client.Description
import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.DbRetailerTable
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityBackfill
import com.faire.proto.data.Retailer
import com.faire.recommendations.f30dWindowStart
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER
import com.faire.settings.Settings
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NEVER_ORDERED_ACTIVITY_WINDOW_DAYS = 30

private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@NeverNotify
@Description(
    "Generate thematic ideas for active never-ordered, F30D and opening-soon retailers with generation enabled, " +
        "created on or after THEMATIC_IDEAS_MIN_RETAILER_CREATED_AT_MILLIS. " +
        "Launch with batch size 10, 1 thread and extra sleep 60000 ms to space batches 1 minute apart.",
)
internal class NuxAndOpeningSoonThematicIdeasBackfill @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val thematicIdeasJobPublisher: ThematicIdeasJobPublisher,
    private val settings: Settings,
    private val generationDataBuilder: ThematicIdeasGenerationDataBuilder,
    private val retailerEligibilityResolver: ThematicIdeasRetailerEligibilityResolver,
) : YawnExposedEntityBackfill<DbRetailer, RETAILER>() {
    override fun runBatch(keys: List<Token<RETAILER>>, config: BackfillConfig<NoParameters>) {
        val enabledTokens = keys.filterTo(mutableSetOf()) { retailerToken ->
            settings.get(retailerToken, ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER)
        }
        if (enabledTokens.isEmpty()) return

        if (config.dryRun) {
            logger.info(
                "Dry run: would generate thematic ideas for ${enabledTokens.size} retailers: " +
                    enabledTokens.joinToString(", ") { it.id },
            )
            return
        }

        val openingSoonTokens = transactor.callReplicaReadOnly { session ->
            RetailerQueries.filterOpeningSoon(session, enabledTokens, openingSoonSignedUpSince())
        }
        val generationDataByRetailer = generationDataBuilder.build(enabledTokens, openingSoonTokens)

        thematicIdeasJobPublisher.publishStaggered(generationDataByRetailer)
    }

    override fun backfill(session: WriteSession, entity: DbRetailer, dryRun: Boolean) {
        error("Backfilled per batch, not per entity")
    }

    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbRetailer, *> {
        val now = clock.currentDateTime()
        return session.createYawnCriteria(DbRetailerTable) { retailers ->
            addGe(retailers.createdAt, retailerEligibilityResolver.minRetailerCreatedAt())
            addOr(
                YawnRestrictions.and(
                    YawnRestrictions.isNull(retailers.firstOrderAt),
                    RetailerQueries.isActiveSince(
                        scope = this,
                        retailers = retailers,
                        since = now.minusDays(NEVER_ORDERED_ACTIVITY_WINDOW_DAYS),
                    ),
                ),
                YawnRestrictions.ge(retailers.firstOrderAt, f30dWindowStart(now)),
                YawnRestrictions.and(
                    YawnRestrictions.eq(retailers.reportedCreationTime, Retailer.ReportedCreationTime.OPENING_SOON),
                    YawnRestrictions.ge(retailers.createdAt, openingSoonSignedUpSince()),
                ),
            )
        }
    }

    private fun openingSoonSignedUpSince() =
        clock.currentDateTime().minusMonths(ThematicIdeasGenerationDataBuilder.OPENING_SOON_SIGNUP_WINDOW_MONTHS)
}
