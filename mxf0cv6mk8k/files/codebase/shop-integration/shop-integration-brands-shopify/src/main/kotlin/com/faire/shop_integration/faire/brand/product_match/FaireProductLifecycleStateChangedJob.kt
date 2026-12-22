package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.ShopifyPreorderClassificationService
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Data class to represent the job to handle the desired lifecycle state change of a product in Faire
 * This job is responsible for publishing the products only for now,
 * as the unpublishing process is already handled by the unlist job [UnlistFaireProductJob].
 */
internal data class FaireProductLifecycleStateChangedJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val posProductId: Id<DbPosProduct>,
    val shopifyProductStatusChange: ShopifyProduct.Status,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken = posLinkToken
}

/**
 * Job handler to handle the desired lifecycle state change of a product in Faire
 * This job handler responsible for publishing the products only for now,
 * as the unpublishing process is already handled by the unlist job handler [UnlistFaireProductJobHandler].
 * A product that preorder sync holds as a draft for the brand to review its selling-plan-only preorders is left as a
 * draft, so the brand reviews it before it goes live.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
@Singleton
internal class FaireProductLifecycleStateChangedJobHandler @Inject internal constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val transactor: Transactor,
    private val brandProductUpdatesPushService: BrandProductUpdatesPushService,
    private val shopifyPreorderClassificationService: ShopifyPreorderClassificationService,
) : TokenScopedJobHandler<RETAILER_POS_LINK, FaireProductLifecycleStateChangedJob>() {
    override fun handleInTokenScope(job: FaireProductLifecycleStateChangedJob): JobRun {
        val posLinkToken = job.identifierToken
        val posProductId = job.posProductId

        if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForPosLink(posLinkToken)) {
            return JobRun.skip("Product status sync is not released for posLink $posLinkToken.")
        }

        val (brandToken, faireProductToken) = transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = ShopifySyncJobValidationHelper.validateBrandLinkFromPosLinkToken(session, posLinkToken)

            if (job.shopifyProductStatusChange == ShopifyProduct.Status.active &&
                dbBrandLink.importProductsToFaireAs != BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
            ) {
                throw JobHandler.SkipJobException(
                    "Brand is not importing products to Faire as published (posLinkToken $posLinkToken).",
                )
            } else if (job.shopifyProductStatusChange != ShopifyProduct.Status.active) {
                throw JobHandler.SkipJobException(
                    "The expected status for the product is not active, skipping.",
                )
            }

            val faireProductToken =
                ShopifySyncJobValidationHelper.validateShopifyProductIsMatchedToExactlyOneNonDeletedFaireProduct(
                    session = session,
                    posLinkToken = posLinkToken,
                    posProductId = posProductId,
                )
            if (FaireBrandProductQueries.findByToken(session, faireProductToken).lifecycle_state2 == PUBLISHED) {
                throw JobHandler.SkipJobException("Faire product [$faireProductToken] is already published, skipping.")
            }
            if (hasPreorderOptionsHeldForReview(session, dbBrandLink, posProductId)) {
                throw JobHandler.SkipJobException(
                    "Faire product [$faireProductToken] has preorder options held for brand review, skipping.",
                )
            }
            Pair(dbBrandLink.faire_brand.token, faireProductToken)
        }

        val updateProductResult = brandProductUpdatesPushService.updateProduct(
            faireProductToken = faireProductToken,
            updateProductRequest = UpdateProductRequest(
                product = BrandProductUpdate(
                    token = faireProductToken.id,
                    brandToken = brandToken.id,
                    lifecycleState = PUBLISHED,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::lifecycleState).build(),
                ),
            ),
            productSyncType = "status",
            suppressApiBadRequests = true,
        )

        return when (updateProductResult) {
            is UpdateProductResult.Success -> JobRun.done(updateProductResult.message)
            is UpdateProductResult.TransientFailure -> JobRun.retry(updateProductResult.message)
            is UpdateProductResult.Error -> JobRun.skip(updateProductResult.message)
        }
    }

    private fun hasPreorderOptionsHeldForReview(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        posProductId: Id<DbPosProduct>,
    ): Boolean {
        val classification = shopifyPreorderClassificationService.classifyPosProductOptions(
            session = session,
            dbBrandLink = dbBrandLink,
            dbPosProduct = session.load(posProductId),
        ) ?: return false
        return classification.reviewOnlyPosProductOptionIds.isNotEmpty()
    }
}
