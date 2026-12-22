package com.faire.shipments.shipping_rate

import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.inject.typeLiteral
import com.faire.shipments.kinesis.ShippingRateKinesisRecorder
import com.faire.shipments.kinesis.ShippingRateKinesisRecorder.ShippingRateRecord
import misk.scope.ActionScopedProviderModule

internal object ShippingRateDataCollectionModule : ActionScopedProviderModule() {
    override fun configure() {
        super.configure()
        install(FirehoseRecorderModule<ShippingRateRecord, ShippingRateKinesisRecorder>())
    }

    override fun configureProviders() {
        bindProvider(
            typeLiteral<Boolean>(),
            annotatedBy = ForShippingRateDataCollection(),
        ) { false }
    }
}
