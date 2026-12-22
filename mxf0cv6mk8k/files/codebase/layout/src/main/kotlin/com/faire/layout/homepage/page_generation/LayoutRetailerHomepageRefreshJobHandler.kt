package com.faire.layout.homepage.page_generation

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.JobWithPublishAt
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_REFRESH_OLD_RETAILER_GENERATION_CAP
import com.faire.layout.generation.HomepageLayoutCalculatorInactiveJob
import com.faire.layout.persistence.DbLayoutElementRefreshV2Table
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import kotlin.math.ceil
import kotlin.math.max

private val logger = Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE)
private const val NUMBER_OF_CHUNKS = 50
private const val MINUTES_BETWEEN_PUBLISHES = 20
private const val IGNORE_WINDOW_IN_HOURS = 24

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class LayoutRetailerHomepageRefreshJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : JobHandler<RetailerHomepageRefreshJob> {
    override fun handle(job: RetailerHomepageRefreshJob): JobRun {
        val tokensToRefresh = getRetailersToRefresh()
        val jobsPerHour = max(1, tokensToRefresh.size / NUMBER_OF_CHUNKS)

        if (tokensToRefresh.isEmpty()) return JobRun.done()

        tokensToRefresh.chunked(jobsPerHour).forEachIndexed { index, tokensToRefreshChunked ->
            val homepageJobs = tokensToRefreshChunked.map { token ->
                JobWithPublishAt(
                    job = HomepageLayoutCalculatorInactiveJob(
                        identifier = token.id,
                        localeKey = null,
                        displayPage = HOMEPAGE,
                        recommenderClassesToUpdate = null,
                        refreshThresholdHours = IGNORE_WINDOW_IN_HOURS,
                    ),
                    publishAt = clock.currentDateTime().plusMinutes(index * MINUTES_BETWEEN_PUBLISHES),
                )
            }
            jobPublisher.delayedPublishInBatch(homepageJobs)
        }

        logger.info(
            "The homepage refresh job published ${tokensToRefresh.size} normal homepage jobs.",
        )

        return JobRun.done()
    }

    private fun getRetailersToRefresh(): List<Token<RETAILER>> = transactor.callReplicaReadOnly { session ->
        val retailerCountRefreshedInMoreThan20Days = findRefreshCountOlderThan(
            session = session,
            refreshTime = clock.currentDateTime().minusDays(20),
        )

        val retailerCountRefreshedInMoreThan60Days = findRefreshCountOlderThan(
            session = session,
            refreshTime = clock.currentDateTime().minusDays(60),
        )
        logger.info(
            "There are $retailerCountRefreshedInMoreThan60Days retailers without homepages in dynamo",
        )

        val maxOldLayoutGenerations = settings.get(HOMEPAGE_REFRESH_OLD_RETAILER_GENERATION_CAP)
        val balancedNumberOfRegenerations = ceil(retailerCountRefreshedInMoreThan20Days.toDouble() / 10).toInt()
        if (balancedNumberOfRegenerations > maxOldLayoutGenerations) {
            logger.warn(
                "The homepage refresh for old retailers is capped by $maxOldLayoutGenerations. " +
                    "The balanced number of generations was $balancedNumberOfRegenerations.",
            )
        }

        val oldestLayoutRefreshes = findOldestLayoutRefreshes(
            session = session,
            maxResults = balancedNumberOfRegenerations.coerceAtMost(maxOldLayoutGenerations),
        )

        logger.info(
            "The homepage refresh job had ${oldestLayoutRefreshes.size} retailers with old Layout.",
        )

        oldestLayoutRefreshes.map { it.toToken<RETAILER>() }
    }

    private fun findRefreshCountOlderThan(session: ReadSession, refreshTime: DateTime): Long {
        return session.createYawnCriteria(DbLayoutElementRefreshV2Table) { refreshes ->
            addEq(refreshes.cid.displayPage, HOMEPAGE)
            addLe(refreshes.lastRefresh, refreshTime)
        }.rowCount()
    }

    private fun findOldestLayoutRefreshes(session: ReadSession, maxResults: Int): List<String> {
        return session.createYawnProjectedCriteria(DbLayoutElementRefreshV2Table) { refreshes ->
            addEq(refreshes.cid.displayPage, HOMEPAGE)
            orderAsc(refreshes.lastRefresh)
            project(refreshes.cid.identifier)
        }.maxResults(maxResults).list()
    }
}
