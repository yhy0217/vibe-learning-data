package com.faire.pdp.information_sections

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.vendor.amazon.KinesisRecord
import java.time.Instant
import com.faire.pdp.proto.ProductInformationSectionKinesisRecord as ProductInformationSectionKinesisRecordProto

data class ProductInformationSectionKinesisRecord(
    val analyticsId: String,
    val retailerToken: String?,
    val productToken: String,
    val type: String,
    val data: String,
    val createdAt: Instant,
) : KinesisRecord, Wireable<ProductInformationSectionKinesisRecordProto> {
    override fun toWire(wireAdapter: WireAdapter): ProductInformationSectionKinesisRecordProto {
        return ProductInformationSectionKinesisRecordProto(
            analytics_id = analyticsId,
            retailer_token = retailerToken,
            product_token = productToken,
            type = type,
            data_ = data,
            created_at = createdAt.toEpochMilli(),
        )
    }
}
