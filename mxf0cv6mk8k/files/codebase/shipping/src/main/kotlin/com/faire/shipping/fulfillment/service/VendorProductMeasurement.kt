package com.faire.shipping.fulfillment.service

import com.faire.proto.measurements.Measurements

data class VendorProductMeasurement(
    val vendorInventoryId: String,
    val sku: String?,
    val caseMeasurements: Measurements?,
)
