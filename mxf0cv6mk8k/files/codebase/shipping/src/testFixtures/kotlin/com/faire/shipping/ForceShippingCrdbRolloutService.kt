package com.faire.shipping

import com.faire.core.lifecycle.FaireLifecycleIdleService
import com.faire.settings.SettingsMutator
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_UNKEYED_LOOKUP_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_UNKEYED_LOOKUP_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_USE_CRDB
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Forces every shipping `*_USE_CRDB` rollout experiment (and their `*_UNKEYED_LOOKUP` siblings) to
 * 100% CRDB at injector startup, for [TestDb.CRDB] mode. `defaultTestValue = false` on those
 * settings otherwise routes any code path that explicitly calls `migratingEntityRouter.route(...)`
 * back to MySQL regardless of [com.faire.persistence.TransactorRouterModule]'s
 * `defaultDatabaseType`, which only covers calls made outside an action scope. Unkeyed lookups
 * (bulk/scan queries with no single owning token — the common shape for job and task handlers, as
 * opposed to single-token actions) are governed by a separate per-family setting
 * (`*_UNKEYED_LOOKUP_USE_CRDB`, see e.g. `FulfillmentOrderShippingDbMigrationConfiguration
 * .useCrdbForUnkeyedLookups`) that must be forced too, or those code paths keep hitting an
 * unmigrated MySQL. Each family's `*_KEY_RESOLUTION_PROBE_ENABLED` must also be forced, or
 * `ServiceMigrationConfiguration.getTargetDatabase`/`getUnkeyedLookupDatabase` record an invariant
 * violation (routing to CRDB while the probe is disabled) the moment `*_USE_CRDB` is forced true.
 */
@Singleton
internal class ForceShippingCrdbRolloutService @Inject constructor(
    private val settingsMutator: SettingsMutator,
) : FaireLifecycleIdleService() {
    override fun startService() {
        settingsMutator.writeSingleValue(THIRD_PARTY_BILLING_SHIPPING_USE_CRDB, true)
        settingsMutator.writeSingleValue(THIRD_PARTY_BILLING_SHIPPING_UNKEYED_LOOKUP_USE_CRDB, true)
        settingsMutator.writeSingleValue(THIRD_PARTY_BILLING_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED, true)
        settingsMutator.writeSingleValue(SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028, true)
        settingsMutator.writeSingleValue(SCHEDULED_PICKUP_SHIPPING_UNKEYED_LOOKUP_USE_CRDB, true)
        settingsMutator.writeSingleValue(SCHEDULED_PICKUP_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED, true)
    }

    override fun stopService() = Unit
}
