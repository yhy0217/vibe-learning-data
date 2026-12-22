package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

private const val POS_OPTION_PAGE_SIZE = 1000
private const val REQUEST_OPTION_SAVE_CHUNK_SIZE = 500
private val SCHEDULE_DELAY: Duration = Duration.standardMinutes(30)
private val EXCLUDED_LIFECYCLE_STATES = setOf(
    Product.LifecycleState.DRAFT,
    Product.LifecycleState.SOFT_DELETED,
)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class CreateEntityResolutionRequestJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobLocker: JobLocker,
    private val settings: Settings,
    private val clock: Clock,
    private val requestFactory: DbBrandEntityResolutionRequest.Factory,
    private val requestStateFactory: DbBrandEntityResolutionRequestState.Factory,
    private val requestOptionFactory: DbBrandEntityResolutionRequestOption.Factory,
) : JobHandler<CreateEntityResolutionRequestJob> {

    override fun handle(job: CreateEntityResolutionRequestJob): JobRun {
        return jobLocker.getLockAndDoWork(lockNameFor(job.identifierToken)) { lockRefresher ->
            createRequestIfEligible(job, lockRefresher)
        }
    }

    private fun createRequestIfEligible(
        job: CreateEntityResolutionRequestJob,
        lockRefresher: JobLocker.LockRefresher,
    ): JobRun {
        return transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByTokenOrNull(session, job.identifierToken)
                ?: return@callPrimary JobRun.skip("Brand link not found.")
            if (dbBrandLink.linkState != DbBrandLink.BrandLinkState.LINKED) {
                return@callPrimary JobRun.skip("Brand link is ${dbBrandLink.linkState}, not LINKED.")
            }
            if (!settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117)) {
                return@callPrimary JobRun.skip(
                    "ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117 is off for this brand.",
                )
            }
            if (BrandEntityResolutionRequestQueries.existsByBrandLinkId(session, dbBrandLink.id)) {
                return@callPrimary JobRun.skip("Brand link already has an entity resolution request.")
            }

            val faireOptionCount = FaireBrandProductOptionQueries.countByBrandTokenExcludingLifecycleStates(
                session = session,
                brandToken = dbBrandLink.faire_brand.token,
                excludeOptionLifecycleStates = EXCLUDED_LIFECYCLE_STATES,
                excludeProductLifecycleStates = EXCLUDED_LIFECYCLE_STATES,
            ).toInt()
            if (faireOptionCount == 0) {
                return@callPrimary JobRun.skip("Brand has no Faire product options.")
            }

            val variants = findShopifyVariants(session, dbBrandLink, lockRefresher)
            if (variants.unparseableCount > 0) {
                logger.warn(
                    "Skipped Shopify variants with a non-numeric external ID",
                    CustomLogDetails.metadata(
                        "brandLinkToken" to dbBrandLink.token,
                        "skippedVariantCount" to variants.unparseableCount,
                    ),
                )
            }
            if (variants.shopifyVariantIds.isEmpty()) {
                return@callPrimary JobRun.skip(
                    "Brand link has no Shopify variants " +
                        "(skipped ${variants.unparseableCount} with a non-numeric external ID).",
                )
            }

            createRequest(session, dbBrandLink, variants.shopifyVariantIds, faireOptionCount, lockRefresher)
            JobRun.done(
                "Created entity resolution request with ${variants.shopifyVariantIds.size} options " +
                    "(skipped ${variants.unparseableCount} with a non-numeric external ID).",
            )
        }
    }

    private fun findShopifyVariants(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        lockRefresher: JobLocker.LockRefresher,
    ): ShopifyVariants {
        val shopifyVariantIds = mutableListOf<Long>()
        var unparseableCount = 0
        var minIdExclusive: Id<DbPosProductOption>? = null
        do {
            lockRefresher.refreshLockOrThrow()
            val page = PosProductOptionQueries.findNonDeletedIdsAndExternalIdsOnNonDeletedProducts(
                session = session,
                posLinkId = dbBrandLink.pos_link.id,
                minIdExclusive = minIdExclusive,
                maxResults = POS_OPTION_PAGE_SIZE,
            )
            for (option in page) {
                val variantId = option.externalId.toLongOrNull()
                if (variantId == null) unparseableCount++ else shopifyVariantIds += variantId
            }
            minIdExclusive = page.lastOrNull()?.id
        } while (page.size == POS_OPTION_PAGE_SIZE)
        return ShopifyVariants(shopifyVariantIds = shopifyVariantIds, unparseableCount = unparseableCount)
    }

    private fun createRequest(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        shopifyVariantIds: List<Long>,
        faireOptionCount: Int,
        lockRefresher: JobLocker.LockRefresher,
    ) {
        val dbRequest = requestFactory.create(
            session = session,
            dbBrandLink = dbBrandLink,
            scheduledAt = clock.currentDateTime().plus(SCHEDULE_DELAY),
            shopifyOptionCount = shopifyVariantIds.size,
            faireOptionCount = faireOptionCount,
        )
        requestStateFactory.create(session, dbRequest)
        for (variantIdChunk in shopifyVariantIds.chunked(REQUEST_OPTION_SAVE_CHUNK_SIZE)) {
            lockRefresher.refreshLockOrThrow()
            val dbOptions = variantIdChunk.map { shopifyVariantId ->
                requestOptionFactory.create(session = session, dbRequest = dbRequest, shopifyVariantId = shopifyVariantId)
            }
            session.flush()
            for (dbOption in dbOptions) {
                session.evict(dbOption)
            }
        }
    }

    companion object {
        fun lockNameFor(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>): String =
            "${CreateEntityResolutionRequestJobHandler::class.java.simpleName}::$brandLinkToken"
    }

    private data class ShopifyVariants(
        val shopifyVariantIds: List<Long>,
        val unparseableCount: Int,
    )
}
