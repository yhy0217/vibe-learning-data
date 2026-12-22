package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource.Companion.SHOPIFY_INTEGRATION_BACKFILL_SOURCE
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.BRAND_LINK_NOT_LINKED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.FAIRE_PRODUCT_HAS_NO_POS_PRODUCT_MATCHES
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.FAIRE_PRODUCT_MATCHED_TO_DIFFERENT_POS_PRODUCT
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.FAIRE_PRODUCT_MATCHED_TO_MULTIPLE_POS_PRODUCTS
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.FAIRE_PRODUCT_NOT_FOUND
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.FAIRE_PRODUCT_NOT_UNPUBLISHED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_DELETED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_HAS_NO_LIVE_OPTIONS
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_NOT_ACTIVE
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_NOT_FOUND
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.POS_PRODUCT_UNPUBLISHED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.STATUS_SYNC_NOT_RELEASED
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductSkipReason.UPDATE_PRODUCT_ERROR
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState.LINKED
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Why a product was left alone. Each reason is reported separately so the wet run's outcome mix can be
 * compared against the dry run's, and a shift in the mix can be caught before the whole file is processed.
 */
internal enum class RepublishIncidentUnlistedProductSkipReason {
    BRAND_LINK_NOT_LINKED,
    STATUS_SYNC_NOT_RELEASED,
    POS_PRODUCT_NOT_FOUND,
    POS_PRODUCT_DELETED,
    POS_PRODUCT_UNPUBLISHED,
    POS_PRODUCT_NOT_ACTIVE,
    POS_PRODUCT_HAS_NO_LIVE_OPTIONS,
    FAIRE_PRODUCT_NOT_FOUND,
    FAIRE_PRODUCT_NOT_UNPUBLISHED,
    FAIRE_PRODUCT_MATCHED_TO_MULTIPLE_POS_PRODUCTS,
    FAIRE_PRODUCT_HAS_NO_POS_PRODUCT_MATCHES,
    FAIRE_PRODUCT_MATCHED_TO_DIFFERENT_POS_PRODUCT,
    UPDATE_PRODUCT_ERROR,
}

/**
 * One product to restore after the `FaireUnlistTargetResolver` regression unpublished it (CG-4808).
 *
 * The CSV that seeds these jobs is a point-in-time snapshot taken while the incident was being sized, so the
 * handler treats it as a candidate list only and re-checks every precondition against live state.
 */
internal data class RepublishIncidentUnlistedProductJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val productToken: Token<PRODUCT>,
    val posProductId: Id<DbPosProduct>,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken = posLinkToken
}

/**
 * Republishes a single product taken down by the regression, re-deriving every precondition from live state.
 *
 * This deliberately does not reuse [FaireProductLifecycleStateChangedJob], which gates on the brand link's
 * `importProductsToFaireAs` preference: a third of the affected products belong to links that import as
 * `DRAFT`, and that gate would silently drop them. The preference governs how *new* imports arrive; these
 * listings were already published before the bug, so restoring them is not a new import. Adding a bypass flag
 * to that job instead would put a switch that disables safety gates inside the live sync path.
 *
 * That job's one-Shopify-product-to-many-Faire-products gate is likewise not reproduced as a blanket refusal:
 * it exists there only because that job must *derive* the Faire product from a POS id, whereas here the Faire
 * product token is known and only the reverse ambiguity matters.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
@Singleton
internal class RepublishIncidentUnlistedProductJobHandler @Inject constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val transactor: Transactor,
    private val brandProductUpdatesPushService: BrandProductUpdatesPushService,
) : TokenScopedJobHandler<RETAILER_POS_LINK, RepublishIncidentUnlistedProductJob>() {
    override fun handleInTokenScope(job: RepublishIncidentUnlistedProductJob): JobRun {
        val brandToken = when (val plan = resolvePublishPlan(job)) {
            is ProductRepublishPlan.Skip -> return JobRun.skip(plan.reason.name)
            is ProductRepublishPlan.Publish -> plan.brandToken
        }

        val updateProductResult = brandProductUpdatesPushService.updateProduct(
            faireProductToken = job.productToken,
            updateProductRequest = UpdateProductRequest(
                product = BrandProductUpdate(
                    token = job.productToken.id,
                    brandToken = brandToken.id,
                    lifecycleState = PUBLISHED,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::lifecycleState).build(),
                ),
                source = SHOPIFY_INTEGRATION_BACKFILL_SOURCE.toProto(),
            ),
            productSyncType = "status",
            suppressApiBadRequests = true,
        )

        return when (updateProductResult) {
            is UpdateProductResult.Success -> JobRun.done(updateProductResult.message)
            is UpdateProductResult.TransientFailure -> JobRun.retry(updateProductResult.message)
            is UpdateProductResult.Error -> JobRun.skip(UPDATE_PRODUCT_ERROR.name)
        }
    }

    private fun resolvePublishPlan(job: RepublishIncidentUnlistedProductJob): ProductRepublishPlan {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = try {
                ShopifySyncJobValidationHelper.validateBrandLinkFromPosLinkToken(session, job.posLinkToken)
            } catch (_: SkipJobException) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(BRAND_LINK_NOT_LINKED)
            }

            if (dbBrandLink.linkState != LINKED) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(BRAND_LINK_NOT_LINKED)
            }

            if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(STATUS_SYNC_NOT_RELEASED)
            }

            val dbPosProduct = PosProductQueries.findByIdOrNull(session, job.posProductId)
                ?: return@callPrimaryReadOnly ProductRepublishPlan.Skip(POS_PRODUCT_NOT_FOUND)

            if (dbPosProduct.deleted) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(POS_PRODUCT_DELETED)
            }
            if (!dbPosProduct.published) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(POS_PRODUCT_UNPUBLISHED)
            }
            if (dbPosProduct.status != ShopifyProduct.Status.active.name) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(POS_PRODUCT_NOT_ACTIVE)
            }
            if (dbPosProduct.undeletedOptions.isEmpty()) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(POS_PRODUCT_HAS_NO_LIVE_OPTIONS)
            }

            val dbFaireProduct = FaireBrandProductQueries.findByTokenOrNull(session, job.productToken)
                ?: return@callPrimaryReadOnly ProductRepublishPlan.Skip(FAIRE_PRODUCT_NOT_FOUND)

            // Re-checked rather than trusted from the CSV: this keeps the job idempotent across retries and
            // avoids overwriting a brand who republished the product themselves before the job ran. It is a
            // read-only check and the update is a separate RPC, so a flip inside that window is still possible.
            if (dbFaireProduct.lifecycle_state2 != UNPUBLISHED) {
                return@callPrimaryReadOnly ProductRepublishPlan.Skip(FAIRE_PRODUCT_NOT_UNPUBLISHED)
            }

            val livePosProductIds = BrandProductOptionMatchQueries.findLivePosProductIdsForFaireProductToken(
                session = session,
                brandLinkId = dbBrandLink.id,
                faireProductToken = job.productToken,
            )
            when {
                livePosProductIds.size > 1 ->
                    ProductRepublishPlan.Skip(FAIRE_PRODUCT_MATCHED_TO_MULTIPLE_POS_PRODUCTS)
                livePosProductIds.isEmpty() ->
                    ProductRepublishPlan.Skip(FAIRE_PRODUCT_HAS_NO_POS_PRODUCT_MATCHES)
                livePosProductIds.single() != job.posProductId ->
                    ProductRepublishPlan.Skip(FAIRE_PRODUCT_MATCHED_TO_DIFFERENT_POS_PRODUCT)
                else -> ProductRepublishPlan.Publish(dbBrandLink.faire_brand.token)
            }
        }
    }

    private sealed interface ProductRepublishPlan {
        data class Publish(val brandToken: Token<BRAND>) : ProductRepublishPlan
        data class Skip(val reason: RepublishIncidentUnlistedProductSkipReason) : ProductRepublishPlan
    }
}
