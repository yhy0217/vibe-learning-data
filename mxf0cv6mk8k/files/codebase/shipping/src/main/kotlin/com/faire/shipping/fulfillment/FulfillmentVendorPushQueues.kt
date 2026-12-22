package com.faire.shipping.fulfillment

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.google.inject.Module

internal object FulfillmentVendorPushQueues {
    inline fun <reified T : JobHandler<FulfillmentCreateOrUpdateProductJob>> createOrUpdateProduct(): Module {
        return AmazonSqsQueueConfig.builder<FulfillmentCreateOrUpdateProductJob>()
            .queueName("fulfillment-create-update-product")
            .handlerClass<T>()
            .jobPriority(JobPriority.NORMAL)
            .buildModule()
    }

    inline fun <reified T : JobHandler<FulfillmentDeactivateVendorVariantJob>> deactivateVariant(): Module {
        return AmazonSqsQueueConfig.builder<FulfillmentDeactivateVendorVariantJob>()
            .queueName("fulfillment-deactivate-vendor-variant")
            .handlerClass<T>()
            .jobPriority(JobPriority.LOW)
            .buildModule()
    }
}
