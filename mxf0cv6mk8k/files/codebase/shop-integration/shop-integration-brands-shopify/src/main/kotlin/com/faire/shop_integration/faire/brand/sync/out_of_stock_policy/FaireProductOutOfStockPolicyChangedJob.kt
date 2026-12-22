package com.faire.shop_integration.faire.brand.sync.out_of_stock_policy

import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.converters.OutOfStockPolicyResolution
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Path
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionRecorder
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncFailureResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class FaireProductOutOfStockPolicyChangedJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductId: Id<DbPosProduct>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@OperationalDoc(
    purpose = """
        Pushes a Shopify product's aggregated "continue selling when out of stock" policy to the matched Faire
        product's allowSalesWhenOutOfStock, for brands that opted in to out-of-stock policy sync. Triggered when a
        variant's inventory policy changes or a variant is added or removed.
    """,
    failureImpact = """
        The Faire product keeps its previous allowSalesWhenOutOfStock until the next policy change. Transient
        catalogs failures retry; unsyncable products are skipped. No financial impact.
    """,
)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@Singleton
internal class FaireProductOutOfStockPolicyChangedJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val brandProductUpdatesPushService: BrandProductUpdatesPushService,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireProductOutOfStockPolicyChangedJob>() {
    override fun handleInTokenScope(job: FaireProductOutOfStockPolicyChangedJob): JobRun {
        val (brandToken, faireProductToken, optionSellsWhenOutOfStock) = resolveProductPolicy(job)
        val resolution = OutOfStockPolicyResolution(
            brandToken = brandToken,
            productIdentifier = "product $faireProductToken (pos product ${job.posProductId})",
            optionSellsWhenOutOfStock = optionSellsWhenOutOfStock,
        )

        val updateProductResult = brandProductUpdatesPushService.updateProduct(
            faireProductToken = faireProductToken,
            updateProductRequest = UpdateProductRequest(
                product = BrandProductUpdate(
                    token = faireProductToken.id,
                    brandToken = brandToken.id,
                    allowSalesWhenOutOfStock = resolution.allowSalesWhenOutOfStock,
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::allowSalesWhenOutOfStock)
                        .build(),
                ),
            ),
            productSyncType = "out_of_stock_policy",
        )

        return when (updateProductResult) {
            is UpdateProductResult.Success -> {
                ShopifyOutOfStockPolicyResolutionRecorder.recordOutOfStockPolicyResolution(Path.PUSH, resolution)
                JobRun.done(updateProductResult.message)
            }
            is UpdateProductResult.TransientFailure -> JobRun.retry(updateProductResult.message)
            is UpdateProductResult.Error -> ContentSyncFailureResolver.resolve(
                faireProductToken = faireProductToken,
                error = updateProductResult,
            )
        }
    }

    private fun resolveProductPolicy(job: FaireProductOutOfStockPolicyChangedJob): ProductPolicy {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(
                session = session,
                brandLinkToken = job.brandLinkToken,
            )
            if (!settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918) ||
                !dbBrandLink.outOfStockPolicySync
            ) {
                throw SkipJobException("Brand has not opted in to out-of-stock policy sync.")
            }
            if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
                throw SkipJobException("Brand has not upgraded to V2 Sales Channel.")
            }

            val faireProductToken =
                ShopifySyncJobValidationHelper.validateShopifyProductIsMatchedToExactlyOneNonDeletedFaireProduct(
                    session = session,
                    posProductId = job.posProductId,
                    posLinkToken = dbBrandLink.pos_link.token,
                )
            ShopifySyncJobValidationHelper.validateFaireProductIsMatchedToExactlyOnePosProduct(
                session = session,
                brandLinkId = dbBrandLink.id,
                faireProductToken = faireProductToken,
                posProductId = job.posProductId,
            )

            ProductPolicy(
                brandToken = dbBrandLink.faire_brand.token,
                faireProductToken = faireProductToken,
                optionSellsWhenOutOfStock = session.load(job.posProductId).undeletedOptions.map { it.sellsWhenOutOfStock },
            )
        }
    }

    private data class ProductPolicy(
        val brandToken: Token<BRAND>,
        val faireProductToken: Token<PRODUCT>,
        val optionSellsWhenOutOfStock: List<Boolean?>,
    )
}
