package com.faire.shipping.migrations.infra

import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.persistence.DatabaseSelector
import com.faire.persistence.GerMode
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.KeyedMigratingEntity
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.settings.ExperimentId
import com.faire.settings.Settings

/**
 * Service migration config for Faire-level shipping tables — carrier account pool, pickup-supported
 * postal codes, carrier blacklists, etc. Single binary flip; no per-row variance.
 *
 * GER is wired through [gerReplicationJobType] and gated by the
 * `FAIRE_OWNED_SHIPPING_GER_MODE` config var (default DISABLED).
 */
object FaireOwnedShippingDbMigrationConfiguration : ServiceMigrationConfiguration<Unit>() {
    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean = true

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean {
        return true
    }

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean {
        return true
    }

    override fun experimentId(identifier: Unit): ExperimentId = ExperimentId.NONE

    override val entityDescription: String = "Faire-level shipping entity"

    override fun gerMode(configVars: ConfigVars): GerMode =
        configVars.getParsed<_, GerMode>(ShippingConfigKey.FAIRE_OWNED_SHIPPING_GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType = FaireOwnedShippingEntityReplicationJobType

    fun applyDatabaseRoutingForFaireOwned(settings: Settings, databaseSelector: DatabaseSelector) {
        applyDatabaseRouting(settings, ExperimentId.NONE, databaseSelector)
    }

    /** Marker for Faire-level shipping entities with no per-owner key. */
    interface FaireLevelMigratingEntity : KeyedMigratingEntity<Unit, FaireOwnedShippingDbMigrationConfiguration> {
        override val configuration: FaireOwnedShippingDbMigrationConfiguration
            get() = FaireOwnedShippingDbMigrationConfiguration

        override val migrationIdentifier: Unit
            get() = Unit

        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }
}
