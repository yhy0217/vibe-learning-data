package com.faire.shipments.kinesis

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.SHIPMENTS_VENDOR_LOG
import com.faire.vendor.amazon.KinesisRecord
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
class ShipmentsVendorLogKinesisRecorder @Inject constructor() :
    BatchedKinesisFirehoseRecorder<ShipmentVendorLogRecord>(
        DeliveryStreamName.withoutEnvironment(SHIPMENTS_VENDOR_LOG),
    ) {
    data class ShipmentVendorLogRecord(
        val requestMethod: String,
        val requestBaseUrl: String,
        val requestUrl: String,
        val requestJson: String?,
        val responseJson: String?,
        val responseCode: Int,
        val brandOrderToken: String?,
        val createdAt: Instant,
    ) : KinesisRecord, Wireable<com.faire.shipping.proto.ShipmentVendorLogRecord> {
        override fun toWire(wireAdapter: WireAdapter): com.faire.shipping.proto.ShipmentVendorLogRecord {
            return com.faire.shipping.proto.ShipmentVendorLogRecord(
                request_method = requestMethod,
                request_base_url = requestBaseUrl,
                request_url = requestUrl,
                request_json = requestJson,
                response_json = responseJson,
                response_code = responseCode,
                brand_order_token = brandOrderToken,
                created_at = createdAt.toEpochMilli(),
            )
        }
    }
}
