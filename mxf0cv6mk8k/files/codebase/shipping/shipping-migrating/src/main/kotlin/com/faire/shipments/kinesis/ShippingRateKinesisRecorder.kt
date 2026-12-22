package com.faire.shipments.kinesis

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.shipments.kinesis.ShippingRateKinesisRecorder.ShippingRateRecord
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.SHIPPING_RATE_DATA_COLLECTION
import com.faire.vendor.amazon.KinesisRecord
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import com.faire.shipping.proto.ShippingRateRecord as ShippingRateRecordProto

@Singleton
class ShippingRateKinesisRecorder @Inject constructor() : BatchedKinesisFirehoseRecorder<ShippingRateRecord>(
    DeliveryStreamName.withProduction(SHIPPING_RATE_DATA_COLLECTION),
) {
    data class ShippingRateRecord(
        val requestMethod: String,
        val requestUrl: String,
        val requestJson: String?,
        val responseJson: String,
        val responseCode: Int,
        val brandOrderToken: String?,
        val createdAt: Instant,
    ) : KinesisRecord, Wireable<ShippingRateRecordProto> {
        override fun toWire(wireAdapter: WireAdapter): ShippingRateRecordProto {
            return ShippingRateRecordProto(
                request_method = requestMethod,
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
