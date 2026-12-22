package com.faire.shipping.fulfillment

import com.faire.core.misk.inject.KAbstractModule
import com.faire.fulfillment.jobs.FulfillmentCreateOrUpdateProductJobHandler
import com.faire.fulfillment.jobs.FulfillmentDeactivateVendorVariantJobHandler
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.task.FulfillmentRequestPushCandidates

internal object ProductionFulfillmentVendorPushModule : KAbstractModule() {
    override fun configure() {
        install(FulfillmentVendorPushQueues.createOrUpdateProduct<FulfillmentCreateOrUpdateProductJobHandler>())
        install(FulfillmentVendorPushQueues.deactivateVariant<FulfillmentDeactivateVendorVariantJobHandler>())
        bind<FulfillmentRequestPushCandidates>().toInstance(
            FulfillmentRequestPushCandidates(FulfillmentRequestQueries::findTokensReadyToPushToVendor),
        )
    }
}
