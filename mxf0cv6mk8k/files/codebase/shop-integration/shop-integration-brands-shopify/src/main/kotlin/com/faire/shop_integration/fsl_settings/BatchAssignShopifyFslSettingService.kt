package com.faire.shop_integration.fsl_settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.ExperimentId
import com.faire.settings.MultiServiceSettingRegistry
import com.faire.settings.SettingAssignmentRecorder
import com.faire.settings.Settings
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient
import com.faire.settings.getBaseMetadata
import com.faire.shop_integration.BatchAssignShopifyFslSettingRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_HOME)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class BatchAssignShopifyFslSettingService @Inject internal constructor(
    private val multiServiceSettingRegistry: MultiServiceSettingRegistry,
    private val settings: Settings,
    private val settingAssignmentRecorder: SettingAssignmentRecorder,
) {
    fun batchAssign(brandToken: Token<BRAND>, assignments: List<BatchAssignShopifyFslSettingRequest.Assignment>) {
        val experimentId = ExperimentId.fromBrandToken(brandToken)
        val settingNames = assignments.mapNotNull { it.setting }
        val metadataByName = multiServiceSettingRegistry.getBaseMetadata(settingNames.toSet())
            .associateBy { it.name }

        val notFoundSettings = settingNames.filter { it !in metadataByName }
        if (notFoundSettings.isNotEmpty()) {
            logger.warn(
                message = "Settings not found in registry",
                metadata = mapOf(
                    "brandToken" to brandToken.id,
                    "settingNames" to notFoundSettings.joinToString(","),
                ),
            )
        }

        for (assignment in assignments) {
            val settingName = assignment.setting ?: continue
            val metadata = metadataByName[settingName] ?: continue

            if (SerializeToClient.SHOPIFY_SALES_CHANNEL !in metadata.serializeToClients) {
                continue
            }

            val buckets = settings.trySelectBuckets(metadata, experimentId)
            val assignmentValue = buckets?.assignmentBucket ?: continue

            val createdAt = assignment.createdAt?.let { DateTime(it, DateTimeZone.UTC) }

            settingAssignmentRecorder.recordAssignment(
                metadata = metadata,
                identifier = experimentId,
                assignmentValue = assignmentValue,
                createdAt = createdAt,
                isPretest = buckets.isPretest,
            )
        }
    }
}
