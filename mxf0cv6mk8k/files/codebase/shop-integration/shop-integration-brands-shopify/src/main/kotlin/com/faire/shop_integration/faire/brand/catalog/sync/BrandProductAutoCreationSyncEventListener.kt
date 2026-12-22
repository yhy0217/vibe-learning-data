package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
internal class BrandProductAutoCreationSyncEventListener @Inject internal constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val productAutoCreationPreconditionValidator: ProductAutoCreationPreconditionValidator,
    private val faireProductSoftDeletionDetector: FaireProductSoftDeletionDetector,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : PosSyncEventListener {
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        // Changes to fields like name and description are not relevant for the product creation job.
        // The ones below are important because we validate them before creating the product.
        val productActivatedOrUndeleted =
            posProductChangeSet[DbPosProduct::status]?.newValue == ShopifyProduct.Status.active.name ||
                posProductChangeSet[DbPosProduct::deleted]?.newValue == false
        val imageBecameReady = ImageReadyTransitionDetector.hasImageTransitionedToReady(posProductChangeSet)

        if (!productActivatedOrUndeleted && !imageBecameReady) {
            return
        }

        val creationCandidate = findCreationCandidate(posProductId, productActivatedOrUndeleted) ?: return

        if (creationCandidate.matchedFaireProductTokens.isNotEmpty()) {
            val recreationMayBeNeeded =
                productActivatedOrUndeleted && mayMatchedFaireProductBeSoftDeleted(posProductId, creationCandidate)
            if (!recreationMayBeNeeded) {
                return
            }
        }

        jobPublisher.publish(
            CreateFaireBrandProductJob(
                brandLinkToken = creationCandidate.brandLinkToken,
                posProductId = posProductId,
            ),
        )
    }

    private fun findCreationCandidate(
        posProductId: Id<DbPosProduct>,
        productActivatedOrUndeleted: Boolean,
    ): CreationCandidate? = transactor.callPrimaryReadOnly { session ->
        val dbPosProduct = session.load(posProductId)

        if (!productActivatedOrUndeleted && dbPosProduct.status != ShopifyProduct.Status.active.name) {
            return@callPrimaryReadOnly null
        }

        if (productAutoCreationPreconditionValidator.isPosProductDeleted(session, posProductId)) {
            return@callPrimaryReadOnly null
        }

        val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, dbPosProduct.pos_link_id)

        if (dbBrandLink == null) {
            logger.warn("Brand link not found for pos product", mapOf("pos_product_id" to posProductId))
            return@callPrimaryReadOnly null
        }

        if (dbBrandLink.pos_link.posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND) {
            return@callPrimaryReadOnly null
        }

        if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
            return@callPrimaryReadOnly null
        }

        if (!productAutoCreationPreconditionValidator.hasFinishedIntegrationOnboarding(session, dbBrandLink.id)) {
            return@callPrimaryReadOnly null
        }

        CreationCandidate(
            brandLinkToken = dbBrandLink.token,
            brandToken = dbBrandLink.faire_brand.token,
            matchedFaireProductTokens = productAutoCreationPreconditionValidator.findMatchedFaireProductTokens(
                session = session,
                posProductId = posProductId,
            ),
        )
    }

    private fun mayMatchedFaireProductBeSoftDeleted(
        posProductId: Id<DbPosProduct>,
        creationCandidate: CreationCandidate,
    ): Boolean = runCatching {
        faireProductSoftDeletionDetector.anySoftDeleted(
            brandToken = creationCandidate.brandToken,
            productTokens = creationCandidate.matchedFaireProductTokens,
        )
    }.getOrElse { throwable ->
        logger.warn(
            throwable,
            "Could not check whether matched Faire products are soft-deleted, publishing product creation job",
            mapOf("pos_product_id" to posProductId),
        )
        true
    }

    private data class CreationCandidate(
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        val brandToken: Token<BRAND>,
        val matchedFaireProductTokens: Set<Token<PRODUCT>>,
    )

    companion object {
        val PRODUCT_PROPERTIES_RELEVANT_TO_PRODUCT_AUTO_CREATION = setOf(
            DbPosProduct::deleted,
            DbPosProduct::imagesV2,
            DbPosProduct::status,
        )
    }
}
