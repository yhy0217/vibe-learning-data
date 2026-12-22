package com.faire.catalogs.product_listing_quality.service.content_suggestions

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.proto.data.Product
import com.faire.vendor.amazon.KinesisRecord
import java.time.Instant
import com.faire.proto.product_listing_quality.ListingQualityProductChangeEvent as ListingQualityProductChangeEventProto

/** Subset of [com.faire.catalogs.persistence.entities.DbCatalogProduct] fields relevant to listing-quality content suggestions. */
internal data class ListingQualityProductChangeEvent(
    val productToken: String,
    val version: Long,
    val name: String,
    val description: String?,
    val bestImageToken: String?,
    val imageTokens: List<String>?,
    val lifecycleState: Product.LifecycleState,
    val changedAt: Instant,
) : KinesisRecord, Wireable<ListingQualityProductChangeEventProto> {
    override fun toWire(wireAdapter: WireAdapter): ListingQualityProductChangeEventProto {
        return ListingQualityProductChangeEventProto(
            product_token = productToken,
            version = version,
            name = name,
            description = description,
            best_image_token = bestImageToken,
            image_tokens = imageTokens.orEmpty(),
            lifecycle_state = lifecycleState,
            changed_at = changedAt.toEpochMilli(),
        )
    }
}
