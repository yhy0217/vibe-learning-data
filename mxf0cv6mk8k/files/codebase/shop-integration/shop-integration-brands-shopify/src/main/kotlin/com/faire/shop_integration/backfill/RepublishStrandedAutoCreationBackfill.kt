package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.api.common.toValidatedToken
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@NeverNotify
internal class RepublishStrandedAutoCreationBackfill @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) : YawnParameterizedBackfill<DbPosProduct, RepublishStrandedAutoCreationBackfill.Params>() {

    data class Params(
        @Description(
            "The RETAILER_POS_BRAND_LINK token of the brand link whose stranded Shopify products should get a new " +
                "CreateFaireBrandProductJob.",
        )
        val brandLinkToken: String,
        @Description(
            "Optional comma-separated POS product ids (pos_products.id) to narrow the run. When omitted, every " +
                "active, non-deleted POS product of the brand link is scanned.",
        )
        val posProductIds: String? = null,
        @Description(
            "Run on a brand link that has automatic product matching off. On such a link the job does not match " +
                "SKUs before creating, so a product the brand already built on Faire by hand gets a second copy. " +
                "Check the brand's Faire catalog before turning this on.",
        )
        val allowWithoutAutomaticMatching: Boolean = false,
    )

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbPosProduct, *> {
        val brandLinkToken = config.parameters.brandLinkToken.toValidatedToken<RETAILER_POS_BRAND_LINK>()
        val posLinkId = BrandLinkQueries.findByToken(session, brandLinkToken).pos_link.id
        val posProductIds = RepublishStrandedAutoCreationEligibility.parsePosProductIds(config.parameters.posProductIds)

        return session.createYawnCriteria(DbPosProductTable) { posProducts ->
            addEq(posProducts.pos_link_id, posLinkId)
            addEq(posProducts.deleted, false)
            addEq(posProducts.status, ShopifyProduct.Status.active.name)
            if (posProductIds != null) {
                addIn(posProducts.id, posProductIds)
            }
        }
    }

    override fun runBatch(keys: List<Id<DbPosProduct>>, config: BackfillConfig<Params>) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            val brandLinkToken = config.parameters.brandLinkToken.toValidatedToken<RETAILER_POS_BRAND_LINK>()
            val context = mapOf("brandLinkToken" to brandLinkToken, "dryRun" to config.dryRun)
            when (val batch = loadBatch(brandLinkToken, keys, config.parameters.allowWithoutAutomaticMatching)) {
                is BatchState.LinkSkipped -> logger.info(
                    "Skipping stranded auto-creation republish: brand link is not eligible",
                    context + mapOf("reason" to batch.reason),
                )
                is BatchState.Candidates -> republish(brandLinkToken, batch.decisions, config.dryRun, context)
            }
        }
    }

    override fun backfill(
        session: WriteSession,
        entity: DbPosProduct,
        config: BackfillConfig<Params>,
    ) {
        error("RepublishStrandedAutoCreationBackfill processes POS products in runBatch")
    }

    private fun loadBatch(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        keys: List<Id<DbPosProduct>>,
        allowWithoutAutomaticMatching: Boolean,
    ): BatchState = transactor.callPrimaryReadOnly { session ->
        val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
        val linkSkipReason = RepublishStrandedAutoCreationEligibility.linkSkipReason(
            StrandedAutoCreationLinkFacts(
                isShopifySalesChannelBrand = dbBrandLink.pos_link.posSource == SHOPIFY_SALES_CHANNEL_BRAND,
                linkState = dbBrandLink.linkState,
                hasFinishedOnboarding = dbBrandLink.integrationOnboardingStage == PREFERENCES_SAVED,
                hasImportToFaireLifecycleState = dbBrandLink.importProductsToFaireAs != null,
                isAutoCreationReleased = productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(
                    session,
                    dbBrandLink,
                ),
                hasAutomaticProductMatching = dbBrandLink.automaticProductMatching,
            ),
            allowWithoutAutomaticMatching = allowWithoutAutomaticMatching,
        )
        if (linkSkipReason != null) {
            return@callPrimaryReadOnly BatchState.LinkSkipped(linkSkipReason)
        }
        val now = clock.currentInstant()
        BatchState.Candidates(
            RepublishStrandedAutoCreationBackfillQueries.findProductFacts(
                session = session,
                brandLinkId = dbBrandLink.id,
                posLinkId = dbBrandLink.pos_link.id,
                posProductIds = keys,
            ).associate { facts -> facts.posProductId to RepublishStrandedAutoCreationEligibility.decide(facts, now) },
        )
    }

    private fun republish(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        decisions: Map<Id<DbPosProduct>, StrandedAutoCreationDecision>,
        dryRun: Boolean,
        context: Map<String, Any>,
    ) {
        val eligibleIds = decisions.filterValues { it == StrandedAutoCreationDecision.ELIGIBLE }.keys
        val summary = context + mapOf(
            "decisionCounts" to decisions.values.groupingBy { it }.eachCount(),
            "eligibleCount" to eligibleIds.size,
            "eligiblePosProductIds" to eligibleIds.joinToString(","),
        )
        if (dryRun) {
            logger.info("[dry-run] would republish CreateFaireBrandProductJob for stranded POS products", summary)
            return
        }

        var publishFailure: RepublishStrandedAutoCreationException? = null
        for (posProductId in eligibleIds) {
            try {
                jobPublisher.publish(
                    CreateFaireBrandProductJob(
                        brandLinkToken = brandLinkToken,
                        posProductId = posProductId,
                    ),
                )
            } catch (e: Exception) {
                logger.warn(
                    throwable = e,
                    message = "Failed to publish CreateFaireBrandProductJob; will retry the batch after finishing it",
                    metadata = context + mapOf("posProductId" to posProductId),
                )
                publishFailure = publishFailure ?: RepublishStrandedAutoCreationException(
                    "Failed to publish CreateFaireBrandProductJob for posProductId=$posProductId",
                    e,
                )
            }
        }
        logger.info("Republished CreateFaireBrandProductJob for stranded POS products", summary)
        if (publishFailure != null) {
            throw publishFailure
        }
    }

    private sealed interface BatchState {
        data class LinkSkipped(val reason: StrandedAutoCreationLinkSkipReason) : BatchState

        data class Candidates(val decisions: Map<Id<DbPosProduct>, StrandedAutoCreationDecision>) : BatchState
    }
}

internal class RepublishStrandedAutoCreationException(
    message: String,
    cause: Throwable,
) : RuntimeException(message, cause)
