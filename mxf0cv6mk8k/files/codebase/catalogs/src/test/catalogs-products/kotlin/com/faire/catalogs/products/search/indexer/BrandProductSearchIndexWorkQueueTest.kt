package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.post_transaction_work.PostTransactionWorkDynamicConfig
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkHandler
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkQueue
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_CLAIM_LEASES
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexWorkQueueTest {
    private val settings = mockk<Settings> {
        every { get(BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_CLAIM_LEASES) } returns 1
        every { get(BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY) } returns 1
    }

    @Test
    fun `queue name stays the persisted routing key`() {
        assertThat(BrandProductSearchIndexWorkQueue.queueName).isEqualTo("brand-product-search-index")
    }

    @Test
    fun `config is owned by the queue's product area`() {
        val config = BrandProductSearchIndexWorkQueue.toConfig(mockk<BrandProductSearchIndexWorkHandler>(), settings)

        assertThat(config.payloadAdapter).isEqualTo(BrandProductSearchIndexRefresh.ADAPTER)
        assertThat(config.owningProductArea).isEqualTo(ProductArea.BRAND_PORTAL_SEARCH)
    }

    @Test
    fun `claim lease count comes from its setting and stays within the bucket space`() {
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_CLAIM_LEASES) } returns 8
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY) } returns 6

        val claimLeases = dynamicConfig().claimLeases

        assertThat(claimLeases).isEqualTo(8)
        assertThat(claimLeases).isBetween(1, BrandProductSearchIndexWorkQueue.shardSpace.claimBuckets)
    }

    @Test
    fun `handler concurrency comes from its setting`() {
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_CLAIM_LEASES) } returns 8
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_INDEX_WORK_HANDLER_CONCURRENCY) } returns 6

        val dynamicConfig = dynamicConfig()

        assertThat(dynamicConfig.maxHandlerConcurrency).isEqualTo(6)
    }

    private fun dynamicConfig(): PostTransactionWorkDynamicConfig = BrandProductSearchIndexWorkQueue
        .toConfig(mockk<BrandProductSearchIndexWorkHandler>(), settings)
        .dynamicConfigProvider()
}
