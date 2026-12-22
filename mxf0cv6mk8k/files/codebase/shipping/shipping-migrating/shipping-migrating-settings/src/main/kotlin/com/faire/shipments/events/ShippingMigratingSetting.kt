package com.faire.shipments.events

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

/**
 * Settings driving the shipping write-enforcement rollout.
 *
 * Two coordinated lists key entities by `Db*` class simple name:
 * - [SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES]: log non-shipping writes; do not throw
 * - [SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES]: throw on non-shipping writes
 *
 * If an entity name appears in both lists, ENFORCE wins.
 */
object ShippingMigratingSetting : ObjectSettingsCollectionDefinition(ProductArea.SHIPPING) {
    val SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES: ConfigurationSetting<List<String>, Unit>
        by configuration(
            identifierType = NoIdentifier,
            docs = """
                Simple class names of `DbShippingMigratingReplicatedEntity` subtypes whose
                non-shipping writes should be logged but NOT thrown. Used during burn-in
                before flipping an entity into the enforce list.
            """.trimIndent(),
            defaultValue = listOf(),
        )

    val SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES: ConfigurationSetting<List<String>, Unit>
        by configuration(
            identifierType = NoIdentifier,
            docs = """
                Simple class names of `DbShippingMigratingReplicatedEntity` subtypes whose
                non-shipping writes should throw. Move entities here from the shadow list
                once burn-in shows no unexpected violations.
            """.trimIndent(),
            defaultValue = listOf(),
        )

    val SHIPPING_WRITE_ENFORCEMENT_SHADOW_LOGGING_ENABLED: ConfigurationSetting<Boolean, Unit>
        by configuration(
            identifierType = NoIdentifier,
            docs = """
                Whether to log a warning when a non-shipping service writes a shadow-mode
                shipping-owned entity. Disable to silence the high-volume shadow-mode
                violation logs without affecting enforcement behavior.
            """.trimIndent(),
            defaultValue = true,
        )
}
