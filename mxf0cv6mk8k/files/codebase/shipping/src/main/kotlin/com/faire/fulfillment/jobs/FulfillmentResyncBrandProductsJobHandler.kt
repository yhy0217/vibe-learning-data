package com.faire.fulfillment.jobs

import com.faire.address.Country
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.settings.FulfillmentSetting.FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.FulfillmentResyncBrandProductsJob
import com.faire.shipping.fulfillment.jobs.ProductDetails
import com.faire.shipping.fulfillment.jobs.ProductOptionDetails
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentResyncBrandProductsJobHandler @Inject constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : JobHandler<FulfillmentResyncBrandProductsJob> {
    override fun handle(job: FulfillmentResyncBrandProductsJob): JobRun {
        val brandToken = job.brandToken
        val fulfillmentVendor = job.fulfillmentVendor

        val isProductSyncEnabled = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )
        if (!isProductSyncEnabled) {
            logger.info(
                "Skipping product resync - PRODUCT_SYNC not enabled",
                mapOf("brandToken" to brandToken.id, "fulfillmentVendor" to fulfillmentVendor),
            )
            return JobRun.skip("PRODUCT_SYNC not enabled for brand ${brandToken.id}")
        }

        val pageSize = settings.get(FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE)

        val updateJobs = mutableListOf<FulfillmentCreateOrUpdateProductJob>()
        var pageToken: String? = null
        do {
            val response = catalogsServiceClient.listProducts(
                ListProductsRequest(
                    brandToken = brandToken.id,
                    pageSize = pageSize,
                    pageToken = pageToken,
                ),
            )
            for (product in response.products) {
                val productToken = product.token?.toToken<PRODUCT>() ?: continue
                updateJobs += buildCreateOrUpdateJob(brandToken, productToken, product)
            }

            pageToken = response.nextPageToken
        } while (!pageToken.isNullOrEmpty())

        if (updateJobs.isNotEmpty()) {
            jobPublisher.publishInBatch(updateJobs)
        }

        logger.info(
            "Resync completed for brand",
            mapOf<String, Any>(
                "brandToken" to brandToken.id,
                "fulfillmentVendor" to fulfillmentVendor,
                "enqueuedCount" to updateJobs.size,
            ),
        )

        return JobRun.done()
    }

    private fun buildCreateOrUpdateJob(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        product: Product,
    ): FulfillmentCreateOrUpdateProductJob {
        val productDetails = ProductDetails(
            token = productToken,
            name = product.name!!,
            description = product.description,
            unitMultiplier = product.unitMultiplier ?: 1,
            madeInCountry = product.madeInCountry?.let { Country.from(it) },
        )
        val productOptionDetails = product.options.mapNotNull { option ->
            if (option.lifecycleState == Product.LifecycleState.SOFT_DELETED) return@mapNotNull null
            ProductOptionDetails(
                productOptionToken = option.token!!.toToken<PRODUCT_OPTION>(),
                optionName = option.displayName ?: option.name!!,
                hasTesters = option.hasTesters ?: false,
                brandCode = option.brandCode,
                gtin = option.gtin,
                tariffCode = option.tariffCode ?: option.predictedTariffCode,
                wholesalePriceCents = option.prices
                    .firstOrNull { it.geoConstraint?.country == ISO3166Alpha3.USA }
                    ?.wholesalePrice?.amountCents,
            )
        }
        return FulfillmentCreateOrUpdateProductJob(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = productDetails,
            productOptionDetails = productOptionDetails,
        )
    }
}
