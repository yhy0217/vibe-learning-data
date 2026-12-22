package com.faire.shipping.migrations.infra

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.persistence.GerMode
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.KeyedMigratingEntity
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.UnkeyedMigratingEntity
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_SHADOW_READS_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_UNKEYED_LOOKUP_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_WRITE_ENFORCEMENT_ENABLED

object ScheduledPickupShippingDbMigrationConfiguration : ServiceMigrationConfiguration<Token<*>>() {
    override fun enableShadowReads(settings: Settings): Boolean {
        return settings.get(SCHEDULED_PICKUP_SHIPPING_SHADOW_READS_ENABLED)
    }

    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean =
        settings.get(SCHEDULED_PICKUP_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED)

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean {
        return settings.get(experimentId, SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028)
    }

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean {
        return settings.get(SCHEDULED_PICKUP_SHIPPING_UNKEYED_LOOKUP_USE_CRDB)
    }

    override fun experimentId(identifier: Token<*>): ExperimentId {
        require(identifier.type() == BRAND || identifier.type() == RETAILER) {
            "Scheduled pickup owner token must be BRAND or RETAILER, was ${identifier.type()}"
        }
        return ExperimentId.fromNullable(identifier.id)
    }

    override val entityDescription: String = "Scheduled pickup shipping entity"

    override fun gerMode(configVars: ConfigVars): GerMode =
        configVars.getParsed<_, GerMode>(ShippingConfigKey.SCHEDULED_PICKUP_SHIPPING_GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType = ScheduledPickupShippingEntityReplicationJobType

    interface OwnerTokenedScheduledPickupMigratingEntity :
        KeyedMigratingEntity<Token<*>, ScheduledPickupShippingDbMigrationConfiguration> {
        override val configuration: ScheduledPickupShippingDbMigrationConfiguration
            get() = ScheduledPickupShippingDbMigrationConfiguration

        fun ownerToken(): Token<*>?

        override val migrationIdentifier: Token<*>?
            get() = ownerToken()

        override fun writeEnforcementEnabled(settings: Settings): Boolean {
            return settings.get(SCHEDULED_PICKUP_SHIPPING_WRITE_ENFORCEMENT_ENABLED)
        }

        override fun writeEnforcementThrowsOnViolation(settings: Settings): Boolean {
            return writeEnforcementEnabled(settings)
        }

        override fun readEnforcementEnabled(settings: Settings): Boolean {
            return settings.get(SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_ENABLED)
        }

        override fun readEnforcementRecordsAsError(settings: Settings): Boolean {
            return settings.get(SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR)
        }
    }

    interface UnkeyedScheduledPickupMigratingEntity :
        UnkeyedMigratingEntity<ScheduledPickupShippingDbMigrationConfiguration> {
        override val configuration: ScheduledPickupShippingDbMigrationConfiguration
            get() = ScheduledPickupShippingDbMigrationConfiguration

        override fun writeEnforcementEnabled(settings: Settings): Boolean {
            return settings.get(SCHEDULED_PICKUP_SHIPPING_WRITE_ENFORCEMENT_ENABLED)
        }

        override fun writeEnforcementThrowsOnViolation(settings: Settings): Boolean {
            return writeEnforcementEnabled(settings)
        }

        override fun readEnforcementEnabled(settings: Settings): Boolean {
            return settings.get(SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_ENABLED)
        }

        override fun readEnforcementRecordsAsError(settings: Settings): Boolean {
            return settings.get(SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR)
        }
    }
}
