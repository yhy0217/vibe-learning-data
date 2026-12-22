package com.faire.catalogs.products

import com.faire.catalogs.post_transaction_work.PostTransactionWorkDynamicConfig
import com.faire.catalogs.products.service.BackInStockNotificationWorkQueue
import com.faire.catalogs.products.service.ProductBackInStockNotificationWorkHandler
import com.faire.catalogs.products.settings.CatalogsProductsSetting
import com.faire.catalogs.products.settings.CatalogsProductsSetting.BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES
import com.faire.catalogs.products.settings.CatalogsProductsSetting.BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.back_in_stock.ProductBackInStockNotification
import com.faire.settings.FakeSettings
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class BackInStockNotificationWorkQueueTest {
    private val settings = FakeSettings.create(definitions = setOf(CatalogsProductsSetting))

    @Test
    fun `queue name stays the persisted routing key`() {
        assertThat(BackInStockNotificationWorkQueue.queueName).isEqualTo("product-back-in-stock-notification")
    }

    @Test
    fun `config is owned by the queue's product area`() {
        val config = BackInStockNotificationWorkQueue
            .toConfig(mockk<ProductBackInStockNotificationWorkHandler>(), settings)

        assertThat(config.payloadAdapter).isEqualTo(ProductBackInStockNotification.ADAPTER)
        assertThat(config.owningProductArea).isEqualTo(ProductArea.INVENTORY)
    }

    @Test
    fun `claim lease count comes from its setting and stays within the bucket space`() {
        settings.writeSingleValue(BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES, 8)
        settings.writeSingleValue(BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY, 6)

        val claimLeases = dynamicConfig().claimLeases

        assertThat(claimLeases).isEqualTo(8)
        assertThat(claimLeases).isBetween(1, BackInStockNotificationWorkQueue.shardSpace.claimBuckets)
    }

    @Test
    fun `handler concurrency comes from its setting`() {
        settings.writeSingleValue(BACK_IN_STOCK_NOTIFICATION_WORK_CLAIM_LEASES, 8)
        settings.writeSingleValue(BACK_IN_STOCK_NOTIFICATION_WORK_HANDLER_CONCURRENCY, 6)

        val dynamicConfig = dynamicConfig()

        assertThat(dynamicConfig.maxHandlerConcurrency).isEqualTo(6)
    }

    private fun dynamicConfig(): PostTransactionWorkDynamicConfig = BackInStockNotificationWorkQueue
        .toConfig(mockk<ProductBackInStockNotificationWorkHandler>(), settings)
        .dynamicConfigProvider()
}
