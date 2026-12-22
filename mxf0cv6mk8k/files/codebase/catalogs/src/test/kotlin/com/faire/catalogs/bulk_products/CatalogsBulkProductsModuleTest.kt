package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ExpressQueueProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.spi.Elements
import com.google.inject.spi.InstanceBinding
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CatalogsBulkProductsModuleTest {
    private val queueConfigs = Elements.getElements(CatalogsBulkProductsModule)
        .asSequence()
        .filterIsInstance<InstanceBinding<*>>()
        .mapNotNull { it.instance as? AmazonSqsQueueConfig<*> }
        .toList()

    @Test
    fun `standard chunk queue allows 10 attempts and receives one message at a time`() {
        val config = queueConfigs.single { it.jobClass == ProductGroupImportJob::class.java }

        with(config) {
            assertThat(queueName).isEqualTo("process-chunks-brand-bulk-products-xlsx")
            assertThat(maxAttempts).isEqualTo(10)
            assertThat(maxMessagesPerReceive).isEqualTo(1)
        }
    }

    @Test
    fun `express chunk queue allows 10 attempts and receives one message at a time`() {
        val config = queueConfigs.single { it.jobClass == ExpressQueueProductGroupImportJob::class.java }

        with(config) {
            assertThat(queueName).isEqualTo("express-process-chunks-brand-bulk-products-xlsx")
            assertThat(maxAttempts).isEqualTo(10)
            assertThat(maxMessagesPerReceive).isEqualTo(1)
        }
    }
}
