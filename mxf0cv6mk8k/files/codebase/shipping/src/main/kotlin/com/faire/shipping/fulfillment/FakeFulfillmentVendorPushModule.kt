package com.faire.shipping.fulfillment

import com.faire.core.misk.inject.KAbstractModule
import com.faire.fulfillment.staging_simulation.StagingFulfillmentCreateOrUpdateProductJobHandler
import com.faire.fulfillment.staging_simulation.StagingFulfillmentDeactivateVendorVariantJobHandler
import com.faire.fulfillment.staging_simulation.StagingFulfillmentRequestQueries
import com.faire.shipping.fulfillment.task.FulfillmentRequestPushCandidates

internal object FakeFulfillmentVendorPushModule : KAbstractModule() {
    override fun configure() {
        install(FulfillmentVendorPushQueues.createOrUpdateProduct<StagingFulfillmentCreateOrUpdateProductJobHandler>())
        install(FulfillmentVendorPushQueues.deactivateVariant<StagingFulfillmentDeactivateVendorVariantJobHandler>())
        bind<FulfillmentRequestPushCandidates>().toInstance(
            FulfillmentRequestPushCandidates(StagingFulfillmentRequestQueries::findTokensReadyToPushToVendor),
        )
    }
}
