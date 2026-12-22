package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.BULK_IMAGE_MATCHER_BEHAVIOURS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkImageMatcherBehaviour
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

private val DEFAULT_CONFIG = BulkImageMatcherConfig(
    delivery = Delivery.LOG_ONLY,
    statusBehaviour = StatusBehaviour.KEEP_TEMPLATE,
)

private val DEFAULT_CONFIGS: Map<BulkImageMatcher, BulkImageMatcherConfig> =
    BulkImageMatcher.entries.associateWith { DEFAULT_CONFIG }

data class BulkImageMatcherConfig(
    val delivery: Delivery,
    val statusBehaviour: StatusBehaviour,
)

@Singleton
class BulkImageMatcherConfigResolver @Inject internal constructor(
    private val settings: Settings,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
) {
    fun resolve(brandToken: Token<BRAND>): Map<BulkImageMatcher, BulkImageMatcherConfig> {
        if (!llmBulkUploadAndActionsExperiment.isEnabled(brandToken)) return DEFAULT_CONFIGS
        val behaviours = readBehaviours(brandToken) ?: return DEFAULT_CONFIGS
        return BulkImageMatcher.entries.associateWith { toConfig(behaviours[it.name]) }
    }

    private fun readBehaviours(brandToken: Token<BRAND>): Map<String, BulkImageMatcherBehaviour>? {
        return try {
            settings.get(brandToken, BULK_IMAGE_MATCHER_BEHAVIOURS)
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to read BULK_IMAGE_MATCHER_BEHAVIOURS, using defaults",
                mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id),
            )
            null
        }
    }

    private fun toConfig(behaviour: BulkImageMatcherBehaviour?): BulkImageMatcherConfig {
        val delivery = behaviour?.delivery.takeUnless { it == Delivery.DELIVERY_UNKNOWN }
        val statusBehaviour = behaviour?.statusBehaviour
            .takeUnless { it == StatusBehaviour.STATUS_BEHAVIOUR_UNKNOWN }
        return BulkImageMatcherConfig(
            delivery = delivery ?: DEFAULT_CONFIG.delivery,
            statusBehaviour = statusBehaviour ?: DEFAULT_CONFIG.statusBehaviour,
        )
    }
}
