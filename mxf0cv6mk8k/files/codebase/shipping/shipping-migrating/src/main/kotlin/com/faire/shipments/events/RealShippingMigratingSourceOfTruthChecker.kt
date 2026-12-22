package com.faire.shipments.events

import com.faire.multi_services.MigratingSourceOfTruthChecker
import com.faire.multi_services.MigratingSourceOfTruthChecker.EnforcementMode
import com.faire.settings.Settings
import com.faire.shipments.events.ShippingMigratingSetting.SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES
import com.faire.shipments.events.ShippingMigratingSetting.SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
internal class RealShippingMigratingSourceOfTruthChecker @Inject internal constructor(
    private val settingsProvider: Provider<Settings>,
) : MigratingSourceOfTruthChecker<DbShippingMigratingReplicatedEntity<*>> {

    override fun enforcementMode(
        entityClass: KClass<out DbShippingMigratingReplicatedEntity<*>>,
    ): EnforcementMode {
        val className = entityClass.simpleName ?: return EnforcementMode.DISABLED
        val settings = settingsProvider.get()
        return when {
            className in settings.get(SHIPPING_WRITE_ENFORCEMENT_ENFORCE_ENTITIES) -> EnforcementMode.ENFORCE
            className in settings.get(SHIPPING_WRITE_ENFORCEMENT_SHADOW_ENTITIES) -> EnforcementMode.SHADOW
            else -> EnforcementMode.DISABLED
        }
    }
}
