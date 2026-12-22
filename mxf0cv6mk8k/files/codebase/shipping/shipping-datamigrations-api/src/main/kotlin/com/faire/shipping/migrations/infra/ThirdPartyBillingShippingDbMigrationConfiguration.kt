package com.faire.shipping.migrations.infra

import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.persistence.GerMode
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.KeyedMigratingEntity
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_SHADOW_READS_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_UNKEYED_LOOKUP_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_WRITE_ENFORCEMENT_ENABLED

/**
 * Service migration config for third-party billing shipping tables (third-party billing account
 * numbers). Single binary flip; no per-row variance.
 *
 * GER is wired through [gerReplicationJobType] and gated by the
 * `THIRD_PARTY_BILLING_SHIPPING_GER_MODE` config var (default DISABLED).
 */
object ThirdPartyBillingShippingDbMigrationConfiguration : ServiceMigrationConfiguration<Unit>() {
    override fun enableShadowReads(settings: Settings): Boolean {
        return settings.get(THIRD_PARTY_BILLING_SHIPPING_SHADOW_READS_ENABLED)
    }

    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean =
        settings.get(THIRD_PARTY_BILLING_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED)

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean {
        return settings.get(THIRD_PARTY_BILLING_SHIPPING_USE_CRDB)
    }

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean {
        return settings.get(THIRD_PARTY_BILLING_SHIPPING_UNKEYED_LOOKUP_USE_CRDB)
    }

    override fun experimentId(identifier: Unit): ExperimentId = ExperimentId.NONE

    override val entityDescription: String = "Third-party billing shipping entity"

    override fun gerMode(configVars: ConfigVars): GerMode =
        configVars.getParsed<_, GerMode>(ShippingConfigKey.THIRD_PARTY_BILLING_SHIPPING_GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType = ThirdPartyBillingShippingEntityReplicationJobType

    /** Marker for third-party billing shipping entities with no per-owner key. */
    interface ThirdPartyBillingMigratingEntity :
        KeyedMigratingEntity<Unit, ThirdPartyBillingShippingDbMigrationConfiguration> {
        override val configuration: ThirdPartyBillingShippingDbMigrationConfiguration
            get() = ThirdPartyBillingShippingDbMigrationConfiguration

        override val migrationIdentifier: Unit
            get() = Unit

        override fun writeEnforcementEnabled(settings: Settings): Boolean {
            return settings.get(THIRD_PARTY_BILLING_SHIPPING_WRITE_ENFORCEMENT_ENABLED)
        }

        override fun readEnforcementEnabled(settings: Settings): Boolean {
            return settings.get(THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_ENABLED)
        }

        override fun readEnforcementRecordsAsError(settings: Settings): Boolean {
            return settings.get(THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR)
        }
    }
}
