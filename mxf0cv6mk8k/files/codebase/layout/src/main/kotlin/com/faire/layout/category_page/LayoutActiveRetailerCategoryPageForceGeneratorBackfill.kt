package com.faire.layout.category_page

import app.cash.backfila.client.Description
import com.faire.address.Country
import com.faire.backfila.client.BackfillConfig
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIf
import com.faire.common.applyIfNotNull
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.common.NeverNotify
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.LayoutServiceSetting.ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION
import com.faire.layout.category_page.CategoryPageLayoutCompiler
import com.faire.layout.generation.CategoryPageLayoutCalculatorJob
import com.faire.layout.homepage.page_generation.ForceGeneratorRetailerTokenResolver
import com.faire.layout.homepage.page_generation.HomepageForceGeneratorParameters
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.DbRetailerBrandVisitTable
import com.faire.layout.persistence.DbRetailerProductVisitTable
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.layout.persistence.DbRetailerTable
import com.faire.persistence.ReadSession
import com.faire.persistence.TypedCriteria
import com.faire.persistence.WriteSession
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.ParameterizedExposedEntityBackfill
import com.faire.settings.Settings
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DEFAULT_RETAILER_ACTIVITY_PERIOD = 90
private const val RETAILER_COUNTRIES = "retailerCountries"
private const val ACTIVITY_PERIOD_DAYS = "activityPeriodDays"
private const val INCLUDE_ALL_RETAILERS = "includeAllRetailers"

/**
 * Layout service replica of the monolith
 * [com.faire.layout.retailer_layout_recommenders.ActiveRetailerCategoryPageForceGeneratorBackfill].
 *
 * By default, this backfill runs for active retailers. When
 * [HomepageForceGeneratorParameters.retailerTokens] is provided, it runs only for those retailers instead.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@NeverNotify
@Description("Force generate retailer category page layouts for active retailers (layout service)")
internal class LayoutActiveRetailerCategoryPageForceGeneratorBackfill @Inject internal constructor(
    private val clock: Clock,
    private val env: Env,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
    private val categoryPageLayoutCompiler: CategoryPageLayoutCompiler,
) : ParameterizedExposedEntityBackfill<DbRetailer, RETAILER, HomepageForceGeneratorParameters>() {
    override fun backfill(
        session: WriteSession,
        entity: DbRetailer,
        dryRun: Boolean,
    ) = backfill(session = session, entity = entity, dryRun = dryRun, parameters = HomepageForceGeneratorParameters())

    override fun backfill(
        session: WriteSession,
        entity: DbRetailer,
        dryRun: Boolean,
        parameters: HomepageForceGeneratorParameters,
    ) {
        if (!settings.get(ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION) || dryRun) {
            return
        }
        val classNames = parameters.recommenders
        val recommenderClassNames = categoryPageLayoutCompiler.getComponentRecommenders(identifierBased = true, global = true).mapToSet {
            it.getRecommenderClassName()
        }
        if (!classNames.isNullOrEmpty() &&
            !classNames.split(",").all { recommenderClassNames.contains(it) }
        ) {
            return
        }
        jobPublisher.publish(
            CategoryPageLayoutCalculatorJob(
                identifier = entity.token.id,
                recommenderClassesToUpdate = classNames,
            ),
        )
    }

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<HomepageForceGeneratorParameters>,
    ): TypedCriteria<DbRetailer> {
        return criteria(session = session, config = config).asTypedCriteria()
    }

    private fun criteria(
        session: ReadSession,
        config: BackfillConfig<HomepageForceGeneratorParameters>,
    ): EntityYawnQueryBuilder<DbRetailer, *> {
        val retailerTokens = ForceGeneratorRetailerTokenResolver.resolve(config.parameters)
        if (retailerTokens.isNotEmpty()) {
            return session.createYawnCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, retailerTokens)
            }
        }

        val retailerCountryList = config.parametersMap[RETAILER_COUNTRIES]?.utf8()?.split(",")
            ?.mapNotNullToSet { Country.fromIsoCode(it.uppercase().trim()) }
        val activityPeriodDays = config.parametersMap[ACTIVITY_PERIOD_DAYS]?.utf8()?.toIntOrNull()
            ?: DEFAULT_RETAILER_ACTIVITY_PERIOD
        val includeAllRetailers = config.parametersMap[INCLUDE_ALL_RETAILERS]?.utf8()?.toBoolean() == true

        val activeAfter = clock.currentDateTime().minusDays(activityPeriodDays)

        val recentBrandVisitSubquery =
            Yawn.createProjectedDetachedCriteria(DbRetailerBrandVisitTable) { brandVisits ->
                addGe(brandVisits.lastVisitedAt, activeAfter)
                project(brandVisits.cid.retailerToken)
            }.distinct()

        val recentProductVisitSubquery =
            Yawn.createProjectedDetachedCriteria(DbRetailerProductVisitTable) { productVisits ->
                addGe(productVisits.lastPerformedAt, activeAfter)
                project(productVisits.retailerToken)
            }.distinct()

        val recentPurchaseSubquery =
            Yawn.createProjectedDetachedCriteria(DbRetailerPurchasedProductTable) { purchases ->
                addGe(purchases.sourceCreatedAt, activeAfter)
                project(purchases.cid.retailerToken)
            }.distinct()

        return session.createYawnCriteria(DbRetailerTable) { retailers ->
            addIsNotNull(retailers.ownerUserToken)
            addNotEq(retailers.blacklisted, true)
            applyIfNotNull(retailerCountryList) { addIn(retailers.country, it) }
            applyIf(env.isStagingOrPrerelease) {
                addAnd(
                    YawnRestrictions.not(YawnRestrictions.like(retailers.name, "TestShop_%")),
                    YawnRestrictions.not(YawnRestrictions.like(retailers.name, "Arnott's Human Taxidermy%")),
                )
            }
            applyIf(!includeAllRetailers) {
                addOr(
                    YawnSubQueryRestrictions.`in`(retailers.token, recentBrandVisitSubquery),
                    YawnSubQueryRestrictions.`in`(retailers.token, recentProductVisitSubquery),
                    YawnSubQueryRestrictions.`in`(retailers.token, recentPurchaseSubquery),
                    YawnRestrictions.gt(retailers.createdAt, activeAfter),
                )
            }
        }
    }
}
