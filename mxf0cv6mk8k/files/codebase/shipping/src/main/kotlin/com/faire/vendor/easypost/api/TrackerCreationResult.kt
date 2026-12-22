package com.faire.vendor.easypost.api

import com.faire.proto.shipping.api.ShipmentTracker

internal sealed interface TrackerCreationResult {
    data class Success(val tracker: ShipmentTracker) : TrackerCreationResult
    data class Failure(val errorCode: String) : TrackerCreationResult
}
