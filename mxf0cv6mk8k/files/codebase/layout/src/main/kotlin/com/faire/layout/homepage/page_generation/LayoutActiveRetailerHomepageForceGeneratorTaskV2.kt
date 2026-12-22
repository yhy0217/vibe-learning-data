package com.faire.layout.homepage.page_generation

import app.cash.backfila.client.Description
import com.faire.common.TokenType.RETAILER
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutLocaleKeyRetrievalUtil
import com.faire.layout.LayoutServiceSetting.ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION
import com.faire.layout.generation.HomepageLayoutCalculatorBackfillJob
import com.faire.layout.generation.MarketHomepageLayoutCalculatorJob
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.DbRetailerTable
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.LayoutElement
import com.faire.settings.Settings
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Layout service replica of [ActiveRetailerHomepageForceGeneratorTaskV2].
 * Uses the layout service's own replicated DB entities instead of backend-persistence entities.
 *
 * This backfill iterates over all non-blacklisted retailers with an owner and publishes either
 * a [HomepageLayoutCalculatorBackfillJob] or a [MarketHomepageLayoutCalculatorJob] per
 * [HomepageForceGeneratorParameters.displayPageName]. When
 * [HomepageForceGeneratorParameters.retailerTokens] is provided, the backfill runs only for those retailers
 * instead of all active retailers.
 *
 * @param recommenders When specified, only run the specified recommenders instead of a full homepage refresh.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@NeverNotify
@Description("Force generate retailer homepage (layout service)")
internal class LayoutActiveRetailerHomepageForceGeneratorTaskV2 @Inject internal constructor(
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
    private val layoutLocaleKeyRetrievalUtil: LayoutLocaleKeyRetrievalUtil,
) : YawnExposedEntityParametrizedBackfill<DbRetailer, RETAILER, HomepageForceGeneratorParameters>() {
    override fun backfill(session: WriteSession, entity: DbRetailer, dryRun: Boolean) = Unit

    override fun backfill(
        session: WriteSession,
        entity: DbRetailer,
        dryRun: Boolean,
        parameters: HomepageForceGeneratorParameters,
    ) {
        if (!settings.get(ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION) || dryRun) {
            return
        }

        if (parameters.displayPageName == LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2.name) {
            jobPublisher.publish(
                MarketHomepageLayoutCalculatorJob(
                    identifier = entity.token.id,
                    recommenderClassesToUpdate = parameters.recommenders,
                    localeKey = null,
                ),
            )
        } else {
            jobPublisher.publish(
                HomepageLayoutCalculatorBackfillJob(
                    identifier = entity.token.id,
                    recommenderClassesToUpdate = parameters.recommenders,
                    localeKey = layoutLocaleKeyRetrievalUtil.getLocaleKeyFromOwnerUser(entity.token),
                ),
            )
        }
    }

    override fun criteria(
        session: ReadSession,
        parameters: HomepageForceGeneratorParameters,
    ): EntityYawnQueryBuilder<DbRetailer, *> {
        val retailerTokens = ForceGeneratorRetailerTokenResolver.resolve(parameters)

        return session.createYawnCriteria(DbRetailerTable) { retailers ->
            if (retailerTokens.isNotEmpty()) {
                addIn(retailers.token, retailerTokens)
                return@createYawnCriteria
            }

            addIsNotNull(retailers.ownerUserToken)
            addNotEq(retailers.blacklisted, true)
        }
    }
}
