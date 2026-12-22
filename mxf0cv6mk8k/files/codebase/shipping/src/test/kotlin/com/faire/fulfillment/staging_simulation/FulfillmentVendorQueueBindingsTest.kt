package com.faire.fulfillment.staging_simulation

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fulfillment.jobs.FulfillmentCreateOrUpdateProductJobHandler
import com.faire.fulfillment.jobs.FulfillmentDeactivateVendorVariantJobHandler
import com.faire.fulfillment.jobs.PushFulfillmentRequestToVendorJobHandler
import com.faire.shipping.fulfillment.FakeFulfillmentVendorPushModule
import com.faire.shipping.fulfillment.FulfillmentModule
import com.faire.shipping.fulfillment.ProductionFulfillmentVendorPushModule
import com.google.inject.Module
import com.google.inject.spi.Elements
import com.google.inject.spi.InstanceBinding
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentVendorQueueBindingsTest {
    @Test
    fun `production queues use the original vendor handlers`() {
        assertThat(handlersByQueue(ProductionFulfillmentVendorPushModule))
            .containsEntry("fulfillment-create-update-product", FulfillmentCreateOrUpdateProductJobHandler::class.java)
            .containsEntry("fulfillment-deactivate-vendor-variant", FulfillmentDeactivateVendorVariantJobHandler::class.java)
            .containsEntry("fulfillment-requests-push-to-vendor", PushFulfillmentRequestToVendorJobHandler::class.java)
    }

    @Test
    fun `fake vendor push module uses the staging handlers`() {
        assertThat(handlersByQueue(FakeFulfillmentVendorPushModule))
            .containsEntry("fulfillment-create-update-product", StagingFulfillmentCreateOrUpdateProductJobHandler::class.java)
            .containsEntry("fulfillment-deactivate-vendor-variant", StagingFulfillmentDeactivateVendorVariantJobHandler::class.java)
            .containsEntry("fulfillment-requests-push-to-vendor", PushFulfillmentRequestToVendorJobHandler::class.java)
    }

    private fun handlersByQueue(vendorModule: Module): Map<String, Class<*>> =
        Elements.getElements(FulfillmentModule, vendorModule)
            .filterIsInstance<InstanceBinding<*>>()
            .mapNotNull { it.instance as? AmazonSqsQueueConfig<*> }
            .associate { it.queueName to it.handlerClass }
}
