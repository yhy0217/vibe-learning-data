package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

/**
 * Service-level settings for the Catalogs service.
 *
 * These settings configure the Catalogs service behavior and internal functionality
 * (e.g., operational parameters, service limits, integration toggles required by the service).
 * They are **not feature flags** and should not be used to gate user-facing features.
 *
 * ## Service Settings
 * Service settings control operational aspects such as:
 * - Cache TTLs and expiration policies
 * - Batch sizes for event processing
 * - Replication and synchronization parameters
 * - Service-level integration toggles
 * - Deployment-specific operational parameters
 *
 * ## Feature Flags
 * Feature flags should be used for user-facing product features and should live in the
 * feature flag system, not here. Feature flags are for:
 * - A/B tests for end users
 * - Gradual rollout of new UI features
 * - Product capability toggles
 * - User-visible behavior changes
 *
 * @see [Service Settings vs Feature Flags Documentation](../../README.md)
 */
object CatalogsServiceSetting : ObjectSettingsCollectionDefinition(ProductArea.CATALOGS_MIGRATION) {
    val CATALOGS_SERVICE_REPLICATION_PAUSE_TTL: ConfigurationSetting<DurationValue, Unit> by
        configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = """
        Sets the expiry duration for items in the replication pause cache.
        Requires a restart to take effect.
            """.trimIndent(),
            defaultValue = DurationValue.ofMinutes(3),
            defaultTestValue = DurationValue.ofMinutes(3),
            recordAccessInActionMetadata = false,
        )

    val CATALOGS_REDIS_INVENTORY_CACHE_TTL: ServiceSetting<DurationValue> by serviceConfiguration(
        docs = "How long to keep inventory values in redis cache",
        defaultValue = DurationValue.ofHours(30),
    )

    val CATALOGS_PRODUCT_EVENT_CONSUMER_BATCH_SIZE: ServiceSetting<Int> by serviceConfiguration(
        docs = "Number of events per transaction when consuming product events",
        defaultValue = 50,
    )

    val CATALOGS_OWNING_BRANDS_QUERY_CHUNK_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of product option tokens to include per owning-brand lookup query.",
        defaultValue = ReadSession.BATCH_FETCH_CHUNK_SIZE,
        defaultTestValue = ReadSession.BATCH_FETCH_CHUNK_SIZE,
        recordAccessInActionMetadata = false,
    )
}
