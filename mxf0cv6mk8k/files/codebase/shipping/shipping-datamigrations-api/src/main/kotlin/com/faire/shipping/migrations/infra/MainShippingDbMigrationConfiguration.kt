package com.faire.shipping.migrations.infra

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.persistence.GerMode
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.KeyedMigratingEntity
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.UnkeyedMigratingEntity
import com.faire.settings.ExperimentId
import com.faire.settings.Settings

/**
 * Main service migration config for shipping-service entities keyed by brand OR retailer token.
 * Covers `DbShipment` + its children (each routes by the shipment's brand or retailer owner) and
 * brand-only / retailer-only shipping config entities (e.g. `DbFulfillmentCredentials`).
 *
 * GER is wired through [gerReplicationJobType] and gated by the
 * `MAIN_SHIPPING_GER_MODE` config var (default DISABLED).
 */
object MainShippingDbMigrationConfiguration : ServiceMigrationConfiguration<Token<*>>() {
    val UNRESOLVED_OWNER_ROUTING_TOKEN: Token<BRAND> = "b_FAIRE".toToken()

    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean = true

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean {
        return true
    }

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean {
        return true
    }

    override fun experimentId(identifier: Token<*>): ExperimentId {
        require(identifier.type() == BRAND || identifier.type() == RETAILER) {
            "Main shipping owner token must be BRAND or RETAILER, was ${identifier.type()}"
        }
        return ExperimentId.fromNullable(identifier.id)
    }

    override val entityDescription: String = "Main shipping entity"

    override fun gerMode(configVars: ConfigVars): GerMode =
        configVars.getParsed<_, GerMode>(ShippingConfigKey.MAIN_SHIPPING_GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType = MainShippingEntityReplicationJobType

    /**
     * Marker for main shipping entities — those keyed by either a brand or a retailer token. The
     * entity provides the token via [ownerToken]; routing uses whichever token type was returned.
     */
    interface BrandOrRetailerTokenedMigratingEntity :
        KeyedMigratingEntity<Token<*>, MainShippingDbMigrationConfiguration> {
        override val configuration: MainShippingDbMigrationConfiguration
            get() = MainShippingDbMigrationConfiguration

        /** Must be a `Token<BRAND>` or `Token<RETAILER>`; validated at routing time. */
        fun ownerToken(): Token<*>?

        override val migrationIdentifier: Token<*>?
            get() = ownerToken()

        // Main shipping code reads and writes through the @CrdbDefaultCustom transactor, so routing enforcement no
        // longer applies. Read enforcement, its error recording and shadow reads fall back to the base defaults (off).
        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }

    /**
     * Marker for main shipping entities whose owner token cannot be produced cheaply during write
     * validation — e.g. it lives on a parent shipment that may not be loaded while Hibernate is
     * flushing. Relies on the config check only; see [UnkeyedMigratingEntity].
     */
    interface UnkeyedShipmentMigratingEntity : UnkeyedMigratingEntity<MainShippingDbMigrationConfiguration> {
        override val configuration: MainShippingDbMigrationConfiguration
            get() = MainShippingDbMigrationConfiguration

        // Main shipping code reads and writes through the @CrdbDefaultCustom transactor, so routing enforcement no
        // longer applies. Read enforcement, its error recording and shadow reads fall back to the base defaults (off).
        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }
}
