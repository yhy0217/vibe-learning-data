package com.faire.catalogs.products.inventory_signals.service

import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InventoryDaysOfSupplyShadowKinesisRecorder @Inject constructor() :
    BatchedKinesisFirehoseRecorder<InventoryDaysOfSupplyShadowRecord>(
        DeliveryStreamName.withProduction(INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME),
    )
