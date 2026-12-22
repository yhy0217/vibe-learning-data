package com.faire.shop_integration.link.brand

import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.BackgroundLockRefresher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.exception.UnlinkedStateException
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.entity_resolution.CreateEntityResolutionRequestJob
import com.faire.shop_integration.logging.DebugLoggedTokenService
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.time.temporal.ChronoUnit
import kotlin.time.Duration.Companion.minutes

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)

@OperationalDoc(
    purpose = """
        Runs the initial setup after a brand installs the Shopify Sales Channel app: pulls the
        brand's initial Shopify data, copies Faire order matches to the new link, runs the automatic
        SKU product matcher, and then moves the brand link from LINKING to LINKED.
    """,
    failureImpact = """
        Retried with backoff while the setup lock is held elsewhere or on transient errors. On a fatal
        error the setup stage is marked FAILED, and after retries are exhausted the dead-letter handler
        marks it FAILED unless the setup is still running or already finished. The brand stays in LINKING
        and sees setup not completing until a retry or admin reset recovers it. No financial impact.
    """,
)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
@Singleton
internal class ShopifySalesChannelBrandSetupJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val posLinkLifecycleManager: PosLinkLifecycleManager,
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val debugLoggedTokensService: DebugLoggedTokenService,
    private val brandLinkSetupService: BrandLinkSetupService,
    private val jobLocker: JobLocker,
    private val backgroundLockRefresher: BackgroundLockRefresher,
    private val tokenScopingContext: TokenScopingContext<RETAILER_POS_BRAND_LINK>,
    private val globalLock: GlobalLock,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, ShopifySalesChannelBrandSetupJob>() {

    override fun handleInTokenScope(job: ShopifySalesChannelBrandSetupJob): JobRun {
        return withLock(job) { throwIfLockWasLost ->
            logger.info { "Initiating POS setup" }

            // In case the message for this job is delivered more than once and the setup has already been completed, skip job
            if (isBrandLinkLinkedAndHasSetupComplete(job.identifierToken)) {
                return@withLock JobRun.skip(
                    "Skipping sales channel setup as brand link is LINKED and has completed setup",
                )
            }

            debugLoggedTokensService.addTokens(
                setOf(brandLinkScoping.posLinkToken, brandLinkScoping.faireBrandToken, brandLinkScoping.brandLinkToken),
                expiry = clock.currentInstant().plus(3, ChronoUnit.DAYS),
            )

            try {
                setupPos(job, throwIfLockWasLost)
            } catch (e: UnlinkedStateException) {
                logger.error(e, "Error attempting to setup unlinked pos")
                brandLinkSetupService.markInitialSetupFailed()
                return@withLock JobRun.skip(e.message)
            } catch (e: Throwable) {
                logger.error(e, "Fatal error attempting setup new pos.")
                brandLinkSetupService.markInitialSetupFailed()
                return@withLock JobRun.abort(e)
            }

            return@withLock JobRun.done()
        }
    }

    /**
     * Called when the job is dead-lettered after exhausting all retries. Marks the setup `FAILED`
     * so retry and admin reset can recover the link — but only when this message still owns it.
     *
     * A large catalog pull can exceed the job timeout while the thread keeps holding the setup
     * lock. SQS redelivers the message underneath that live run and eventually dead-letters it, so
     * an unguarded write here fails a setup that is still importing (or has already finished), and
     * the live run then dies advancing its stage out of `FAILED`.
     *
     * Ownership cannot be stamped on the link, because SQS preserves `MessageId` across
     * redeliveries: the id that would be recorded on attempt 1 is the same id that dead-letters on
     * the last attempt. The lock is the in-flight signal instead, but it is a best-effort read —
     * Redis replication lag can report a held lock as absent, and the check is not atomic with the
     * write that follows. [BrandLinkSetupFailureGuard] is the second line of defence for both.
     */
    override fun onDeadLettered(
        job: ShopifySalesChannelBrandSetupJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        try {
            val lockName = lockNameFor(job.identifierToken)
            if (globalLock.exists(lockName)) {
                logger.warn {
                    "Skipping FAILED for dead-lettered setup job; lock still held for brand link ${job.identifierToken}"
                }
                return defaultMetricTags
            }

            tokenScopingContext.inTokenScopedContext(job.identifierToken, useReplica = false) {
                val markedFailed = brandLinkSetupService.tryMarkInitialSetupFailed()
                if (markedFailed) {
                    logger.warn {
                        "Dead-lettered setup job for brand link ${job.identifierToken}. Setup stage marked as FAILED."
                    }
                } else {
                    logger.warn {
                        "Skipping FAILED for dead-lettered setup job; brand link ${job.identifierToken} " +
                            "is already LINKED or COMPLETED"
                    }
                }
            }
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to mark setup stage as FAILED for dead-lettered job with brand link ${job.identifierToken}",
            )
        }

        return defaultMetricTags
    }

    private fun setupPos(job: ShopifySalesChannelBrandSetupJob, throwIfLockWasLost: () -> Unit) {
        logger.info { "Setting up ${brandLinkScoping.posType} POS link. [isRelink=${job.relink}]" }

        resetSetupStateIfFailed()
        brandLinkSetupService.markInitialSetupStarted()
        brandLinkSetupService.pullInitialDataFromPos()
        throwIfLockWasLost()
        brandLinkSetupService.pullInitialDataFromFaireAndCopyOrderMatchesToNewLink(
            brandLinkScoping.faireBrandToken,
            brandLinkScoping.brandLinkId,
        )
        throwIfLockWasLost()
        brandLinkSetupService.runAutomaticSkuProductMatcher()
        throwIfLockWasLost()
        brandLinkSetupService.markInitialSetupCompleted()

        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            posLinkLifecycleManager.advanceStateFromLinkingToLinked(session, dbBrandLink.pos_link)
            dbBrandLink.moveToLinkedState()
        }

        if (!job.relink) {
            maybePublishEntityResolutionRequestJob(job.identifierToken)
        }
    }

    private fun maybePublishEntityResolutionRequestJob(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>) {
        try {
            if (settings.get(brandLinkScoping.faireBrandToken, ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117)) {
                jobPublisher.publish(CreateEntityResolutionRequestJob(brandLinkToken))
            }
        } catch (e: Exception) {
            logger.warn(e) { "Failed to publish CreateEntityResolutionRequestJob for brand link $brandLinkToken" }
        }
    }

    private fun resetSetupStateIfFailed() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            if (dbBrandLink.setupStage == BrandLinkSetupStage.FAILED) {
                dbBrandLink.resetSetupStage()
                dbBrandLink.advanceSetupStage(BrandLinkSetupStage.NOT_STARTED)
            }
        }
    }

    private fun isBrandLinkLinkedAndHasSetupComplete(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            val isBrandLinkLinked = dbBrandLink.linkState == DbBrandLink.BrandLinkState.LINKED
            val hasSetupComplete = dbBrandLink.setupStage == BrandLinkSetupStage.COMPLETED
            return@callPrimaryReadOnly isBrandLinkLinked && hasSetupComplete
        }
    }

    private fun withLock(job: ShopifySalesChannelBrandSetupJob, block: (throwIfLockWasLost: () -> Unit) -> JobRun): JobRun {
        val lockName = lockNameFor(job.identifierToken)

        return jobLocker.getLockAndDoWork(
            lockName = lockName,
            lockDuration = LOCK_DURATION_MINUTES_WITH_BACKGROUND_REFRESH,
            handleNotAcquired = { reason ->
                JobRun.tryLater(
                    message = reason,
                    duration = Duration.ofMinutes(TRY_LATER_DURATION_MINUTES),
                )
            },
        ) { lockRefresher ->
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = lockName,
                lockRefresher = lockRefresher,
                refreshIntervalSeconds = LOCK_REFRESH_INTERVAL_SECONDS,
                block = block,
            )
        }
    }

    companion object {
        private const val TRY_LATER_DURATION_MINUTES = 10L
        private const val LOCK_REFRESH_INTERVAL_SECONDS = 60L
        private val LOCK_DURATION_MINUTES_WITH_BACKGROUND_REFRESH = 10.minutes

        /** Shared so [onDeadLettered] probes the same key [withLock] holds during a run. */
        fun lockNameFor(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>): String =
            "${ShopifySalesChannelBrandSetupJobHandler::class.java.simpleName}::$brandLinkToken"
    }
}
