package com.faire.fulfillment.jobs

import com.faire.address.Country
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.resilience.Resilience
import com.faire.shipping.fulfillment.jobs.FulfillmentPushProductsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.proto.FulfillmentConfigType
import io.github.resilience4j.core.IntervalFunction
import io.github.resilience4j.retry.RetryConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private const val INITIAL_BACKOFF_MS = 1000L
private const val MAX_IN_PROCESS_ATTEMPTS = 3

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentPushProductsJobHandler @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val fulfillmentProductService: FulfillmentProductService,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val resilience: Resilience,
    private val randoms: Randoms,
) : JobHandler<FulfillmentPushProductsJob> {
    override fun handle(job: FulfillmentPushProductsJob): JobRun {
        val brandToken = job.brandToken
        val isProductSyncEnabled = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = brandToken,
            fulfillmentVendor = job.fulfillmentVendor,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )
        if (!isProductSyncEnabled) {
            logger.info(
                "Skipping product sync - PRODUCT_SYNC not enabled",
                mapOf("brandToken" to brandToken.id),
            )
            return JobRun.skip("PRODUCT_SYNC not enabled for brand")
        }

        val authorization = fulfillmentProductService.resolveAuthorization(brandToken)

        val retry = resilience.retry(
            // Retry any Exception in-process EXCEPT RateLimited, which must bubble to the SQS
            // retry below instead of burning in-process attempts inside a closed ShipBob window.
            RetryConfig.custom<Any>()
                .maxAttempts(MAX_IN_PROCESS_ATTEMPTS)
                .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(INITIAL_BACKOFF_MS))
                .retryExceptions(Exception::class.java)
                .ignoreExceptions(FulfillmentVendorClientException.RateLimited::class.java)
                .build(),
        )

        val products = catalogsServiceClient.listProducts(
            ListProductsRequest(
                brandToken = brandToken.id,
                pageSize = job.catalogsListProductsPageSize,
                pageToken = job.catalogsListProductsPageToken,
            ),
        ).products

        // The push handler builds a FulfillmentCreateProductRequest itself instead of routing through
        // FulfillmentProductService.handleProductUpdates, so the centralized barcode join in the
        // service doesn't fire for this code path. Fetch the per-option barcodes inline
        // so we can include them in the same way.
        val barcodesByOptionToken = fetchFulfillmentBarcodesByOptionToken(products.activeOptionTokens())

        if (products.isEmpty()) {
            return JobRun.done()
        }

        try {
            // Skip products already pushed to the fulfillment vendor (for idempotency).
            // TODO (FD-307169): Don't skip possibly updating existing products with new options
            val alreadyPushed = transactor.callReplicaReadOnly { session ->
                FulfillmentProductVendorMatchesQueries.existsByProductTokens(
                    session = session,
                    fulfillmentVendor = job.fulfillmentVendor,
                    productTokens = products.map { it.token!!.toToken<PRODUCT>() },
                )
            }
            for (product in products) {
                if (product.token!!.toToken<PRODUCT>() in alreadyPushed) {
                    continue
                }
                try {
                    // TODO (FD-307169): Handle the possibility where we failed to store the DB entity after creating the vendor product
                    retry.execute("FulfillmentOnboarding_createVendorProduct") {
                        createVendorProduct(brandToken, product, barcodesByOptionToken, authorization)
                    }
                } catch (e: FulfillmentVendorClientException.ProductAlreadyExists) {
                    logger.warn(
                        throwable = e,
                        message = "Skipping product after unrecoverable ProductAlreadyExists",
                        metadata = mapOf(
                            "brandToken" to brandToken.id,
                            "productToken" to product.token!!,
                            "existingSkus" to e.existingSkus,
                        ),
                    )
                }
            }
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }

        return JobRun.done()
    }

    private fun createVendorProduct(
        brandToken: Token<BRAND>,
        product: Product,
        barcodesByOptionToken: Map<Token<PRODUCT_OPTION>, List<String>>,
        authorization: String,
    ): FulfillmentProductResponse? {
        val skippedOptionTokens = mutableListOf<String>()
        val options = product.options.mapNotNull { option ->
            if (option.lifecycleState == Product.LifecycleState.SOFT_DELETED) return@mapNotNull null
            val productOptionToken = option.token!!.toToken<PRODUCT_OPTION>()
            val barcodes = barcodesByOptionToken[productOptionToken].orEmpty()
            if (barcodes.isEmpty()) {
                skippedOptionTokens.add(productOptionToken.id)
                return@mapNotNull null
            }
            FulfillmentCreateProductOption(
                productOptionToken = productOptionToken,
                name = option.displayName ?: option.name!!,
                hasTesters = option.hasTesters ?: false,
                sku = option.brandCode,
                gtin = option.gtin,
                tariffCode = option.tariffCode ?: option.predictedTariffCode,
                wholesalePriceCents = option.prices
                    .firstOrNull { it.geoConstraint?.country == ISO3166Alpha3.USA }
                    ?.wholesalePrice?.amountCents,
                fulfillmentBarcodes = barcodes,
            )
        }
        if (skippedOptionTokens.isNotEmpty()) {
            logger.info(
                "Skipping sync to ShipBob of product options without fulfillment barcode",
                mapOf(
                    "productToken" to product.token!!,
                    "productOptionTokens" to skippedOptionTokens,
                ),
            )
        }
        if (options.isEmpty()) {
            logger.info(
                "Skipping product push to ShipBob — no options with fulfillment barcodes to sync",
                mapOf("productToken" to product.token!!, "brandToken" to brandToken.id),
            )
            return null
        }
        return fulfillmentProductService.createVendorProduct(
            brandToken = brandToken,
            product = FulfillmentCreateProductRequest(
                productToken = product.token!!.toToken<PRODUCT>(),
                name = product.name!!,
                description = product.description,
                unitMultiplier = product.unitMultiplier ?: 1,
                madeInCountry = product.madeInCountry?.let { Country.from(it) },
                options = options,
            ),
            authorization = authorization,
        )
    }

    /**
     * Fetch fulfillment-preferences for [optionTokens] in a single RPC. Any failure is allowed to
     * propagate so the SQS consumer fails the job and the message is redriven (or eventually
     * moved to the DLQ) once catalogs recovers, instead of silently dropping the barcode for a
     * page of products during onboarding.
     */
    private fun fetchFulfillmentBarcodesByOptionToken(
        optionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<String>> {
        if (optionTokens.isEmpty()) return mapOf()
        return catalogsServiceClient
            .getProductOptionFulfillmentPreferences(
                GetProductFulfillmentPreferencesRequest(productOptionTokens = optionTokens.map { it.id }),
            )
            .fulfillmentPreferencesByOptionToken
            .mapKeys { (tokenId, _) -> tokenId.toToken<PRODUCT_OPTION>() }
            .mapValues { (_, prefs) -> prefs.fulfillmentBarcodes }
    }

    private fun List<Product>.activeOptionTokens(): List<Token<PRODUCT_OPTION>> {
        return flatMap { product ->
            product.options
                .filter { it.lifecycleState != Product.LifecycleState.SOFT_DELETED }
                .mapNotNull { option -> option.token?.toToken<PRODUCT_OPTION>() }
        }
    }
}
