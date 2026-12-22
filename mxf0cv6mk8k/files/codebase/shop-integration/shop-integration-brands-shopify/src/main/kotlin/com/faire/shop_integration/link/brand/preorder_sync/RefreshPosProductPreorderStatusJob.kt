package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class RefreshPosProductPreorderStatusJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductId: Id<DbPosProduct>,
    val pushDatesForPreordersAlreadyOnFaire: Boolean = false,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@OperationalDoc(
    purpose = """
        Re-runs preorder classification for a matched Shopify product's variants after a field that preorder signals
        or dates are read from changes: the product title or a variant name (title), the description, the tags, the
        theme template, or the product's selling plan membership (preorder app). Updates which variants are recorded
        as preorders in the product's preorder_sync_classified_product_options rows, and pushes the options that
        became preorders or were never applied. With pushDatesForPreordersAlreadyOnFaire, it also pushes the options
        that are already preorders on Faire, so they get new dates. Runs only for brands that sync preorders as
        preorders.
    """,
    failureImpact = """
        The product's classified options keep their previous state until its next signal-source change. The options
        to push are pushed to Faire by PushPreorderFieldsToFaireJob, so a failure here also delays that push. No
        financial impact.
    """,
)
@TagProductArea(ProductArea.PREORDERS)
@Singleton
internal class RefreshPosProductPreorderStatusJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val shopifyPreorderClassificationService: ShopifyPreorderClassificationService,
    private val preorderClassifiedProductOptionPersistor: PreorderClassifiedProductOptionPersistor,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, RefreshPosProductPreorderStatusJob>() {
    override fun handleInTokenScope(job: RefreshPosProductPreorderStatusJob): JobRun {
        return transactor.callPrimary { session ->
            val dbBrandLink = ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(
                session = session,
                brandLinkToken = job.brandLinkToken,
            )
            val faireProductToken =
                ShopifySyncJobValidationHelper.validateShopifyProductIsMatchedToExactlyOneNonDeletedFaireProduct(
                    session = session,
                    posProductId = job.posProductId,
                    posLinkToken = dbBrandLink.pos_link.token,
                )
            val dbPosProduct = session.load(job.posProductId)
            val dbUndeletedOptions = dbPosProduct.undeletedOptions
            val classification = shopifyPreorderClassificationService.classifyPosProductOptions(
                session = session,
                dbBrandLink = dbBrandLink,
                dbPosProduct = dbPosProduct,
            ) ?: throw SkipJobException("Preorder classification is not enabled for brand link ${job.brandLinkToken}")

            val dbOptionPairs = BrandProductOptionMatchQueries
                .getByPosOptionIds(
                    session = session,
                    brandLinkId = dbBrandLink.id,
                    posOptionIds = dbUndeletedOptions.map { it.id },
                    matchStatuses = setOf(MatchStatus.MATCHED),
                )
                .mapNotNull { dbMatch -> dbMatch.pos_product_option?.let { dbMatch.faire_product_option to it } }
            val optionTokensToPush = preorderClassifiedProductOptionPersistor.persistMatchedOptions(
                session = session,
                dbBrandLink = dbBrandLink,
                dbOptionPairs = dbOptionPairs,
                preorderPosProductOptionIds = classification.preorderPosProductOptionIds,
                reviewOnlyPosProductOptionIds = classification.reviewOnlyPosProductOptionIds,
                appliedPosProductOptionIds = setOf(),
                includePreordersAlreadyOnFaire = job.pushDatesForPreordersAlreadyOnFaire,
            )
            if (optionTokensToPush.isNotEmpty()) {
                jobPublisher.publish(
                    PushPreorderFieldsToFaireJob(
                        brandLinkToken = dbBrandLink.token,
                        faireProductToken = faireProductToken,
                        becamePreorderOptionTokens = optionTokensToPush,
                        preorderOptionTokensToPush = optionTokensToPush,
                    ),
                )
            }
            JobRun.done("Refreshed the preorder status of ${dbOptionPairs.size} matched options of pos product ${job.posProductId}")
        }
    }
}
