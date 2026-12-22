package com.faire.shop_integration.kinesis

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.get
import com.faire.proto.data.Product.LifecycleState
import com.faire.shop_integration.ModuleReorg
import com.faire.shop_integration.ModuleReorgTarget
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisRecord
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import com.faire.shop_integration.proto.ShopifyProductAutoCreationAttemptEvent as ShopifyProductAutoCreationAttemptEventProto

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
@ModuleReorg(ModuleReorgTarget.SHOP_INTEGRATION_SHOPIFY_COMMON)
internal class ShopifyProductAutoCreationAttemptsKinesisRecorder @Inject internal constructor(
    private val transactor: Transactor,
) :
    BatchedKinesisFirehoseRecorder<
        ShopifyProductAutoCreationAttemptsKinesisRecorder.ShopifyProductAutoCreationAttemptEvent,
        >(
        DeliveryStreamName.withProduction(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM),
    ) {
    data class ShopifyProductAutoCreationAttemptEvent(
        val brandLinkId: Long,
        val posProductId: Long,
        val posProductExternalId: String,
        val desiredLifecycleState: String,
        val status: String,
        val posProductUpdatedAt: Instant? = null,
        val faireProductToken: String? = null,
        val failureReason: String? = null,
        val emittedAt: Instant,
    ) : KinesisRecord, Wireable<ShopifyProductAutoCreationAttemptEventProto> {
        override fun toWire(wireAdapter: WireAdapter): ShopifyProductAutoCreationAttemptEventProto {
            return ShopifyProductAutoCreationAttemptEventProto(
                brand_link_id = brandLinkId,
                pos_product_id = posProductId,
                pos_product_external_id = posProductExternalId,
                desired_lifecycle_state = desiredLifecycleState,
                status = status,
                pos_product_updated_at = posProductUpdatedAt?.toEpochMilli(),
                faire_product_token = faireProductToken,
                failure_reason = failureReason,
                emitted_at = emittedAt.toEpochMilli(),
            )
        }
    }

    fun record(
        brandToken: Token<BRAND>,
        posProductId: Id<DbPosProduct>,
        desiredLifecycleState: LifecycleState?,
        status: ShopifyProductAutoCreationStatus,
        posProductUpdatedAt: Instant? = null,
        faireProductToken: String? = null,
        failureReason: String? = null,
    ) {
        val (dbPosProduct, dbBrandLink) = transactor.callReplicaReadOnly { session ->
            session.get(posProductId) to BrandLinkQueries.findActiveByBrandToken(session, brandToken)
        }

        if (dbBrandLink != null && dbPosProduct != null) {
            val event = ShopifyProductAutoCreationAttemptEvent(
                brandLinkId = dbBrandLink.id.longValue(),
                posProductId = posProductId.longValue(),
                posProductExternalId = dbPosProduct.external_id,
                posProductUpdatedAt = posProductUpdatedAt,
                desiredLifecycleState = desiredLifecycleState.toString(),
                status = status.toString(),
                faireProductToken = faireProductToken,
                failureReason = failureReason,
                emittedAt = clock.currentInstant(),
            )
            addRecord(event)
        } else {
            logger.warn(
                "posProduct [$dbPosProduct] is not found, " +
                    "or brandLink [$dbBrandLink] is not found.",
            )
        }
    }

    data class CreateProductEventParameter(
        val brandToken: Token<BRAND>,
        val posProductId: Id<DbPosProduct>,
        val desiredLifecycleState: LifecycleState?,
        val posProductUpdatedAt: Instant? = null,
        val fallbackToDraft: Boolean = false,
    )

    companion object {
        const val SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM = "production-shopify_product_auto_creation_attempts"
    }
}

/**
 * This class is responsible for recording the status event of the Shopify product auto creation attempts.
 */
internal enum class ShopifyProductAutoCreationStatus {
    SUCCESS,
    FAILURE,
    SUCCESS_FALLBACK_AS_DRAFT,
    FAILURE_FALLBACK_AS_DRAFT,
}
