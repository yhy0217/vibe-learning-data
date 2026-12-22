package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FulfillmentSetting.FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueuePushProductsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentPushProductsJob
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job handler for [FulfillmentEnqueuePushProductsJob].
 *
 * Fetches all products for the specified brand in pages and enqueues a [FulfillmentPushProductsJob] for each page to
 * be pushed to the fulfillment vendor. Page size is controlled by [FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE].
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentEnqueuePushProductsJobHandler @Inject constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
) : JobHandler<FulfillmentEnqueuePushProductsJob> {
    override fun handle(job: FulfillmentEnqueuePushProductsJob): JobRun {
        val isProductSyncEnabled = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = job.brandToken,
            fulfillmentVendor = job.fulfillmentVendor,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )
        if (!isProductSyncEnabled) {
            return JobRun.skip("PRODUCT_SYNC not enabled for brand ${job.brandToken.id}")
        }
        val pageSize = settings.get(FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE)
        val pageTokens = fetchPageTokens(job.brandToken, pageSize)

        jobPublisher.publishInBatch(
            pageTokens.map { pageToken ->
                FulfillmentPushProductsJob(
                    brandToken = job.brandToken,
                    fulfillmentVendor = job.fulfillmentVendor,
                    catalogsListProductsPageSize = pageSize,
                    catalogsListProductsPageToken = pageToken,
                )
            },
        )

        return JobRun.done()
    }

    private fun fetchPageTokens(brandToken: Token<BRAND>, pageSize: Int): List<String?> {
        val pageTokens = mutableListOf<String?>(null) // First page token is `null`, while subsequent pages have non-null tokens.

        var pageToken: String? = null
        do {
            val response = catalogsServiceClient.listProducts(
                ListProductsRequest(
                    brandToken = brandToken.id,
                    pageSize = pageSize,
                    pageToken = pageToken,
                ),
            )
            pageToken = response.nextPageToken
            if (pageToken != null) {
                pageTokens.add(pageToken)
            }
        } while (response.products.size == pageSize && pageToken != null)

        return pageTokens
    }
}
