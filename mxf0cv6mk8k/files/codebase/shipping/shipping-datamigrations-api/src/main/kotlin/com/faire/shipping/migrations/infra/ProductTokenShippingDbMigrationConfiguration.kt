package com.faire.shipping.migrations.infra

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.persistence.GerMode
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.KeyedMigratingEntity
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.settings.ExperimentId
import com.faire.settings.Settings

/**
 * Service migration config for product-keyed shipping entities, e.g. `DbFulfillmentProductVendorMatches`.
 *
 * GER is wired through [gerReplicationJobType] and gated by the
 * `PRODUCT_TOKEN_SHIPPING_GER_MODE` config var (default DISABLED).
 */
object ProductTokenShippingDbMigrationConfiguration : ServiceMigrationConfiguration<Token<PRODUCT>>() {
    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean = true

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean {
        return true
    }

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean {
        return true
    }

    override fun experimentId(identifier: Token<PRODUCT>): ExperimentId = ExperimentId.fromProductToken(identifier)

    override val entityDescription: String = "Product-keyed shipping entity"

    override fun gerMode(configVars: ConfigVars): GerMode =
        configVars.getParsed<_, GerMode>(ShippingConfigKey.PRODUCT_TOKEN_SHIPPING_GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType = ProductTokenShippingEntityReplicationJobType

    /** Marker for product-keyed shipping entities. */
    interface ProductTokenedMigratingEntity :
        KeyedMigratingEntity<Token<PRODUCT>, ProductTokenShippingDbMigrationConfiguration> {
        override val configuration: ProductTokenShippingDbMigrationConfiguration
            get() = ProductTokenShippingDbMigrationConfiguration

        val productToken: Token<PRODUCT>

        override val migrationIdentifier: Token<PRODUCT>
            get() = productToken

        override fun writeEnforcementEnabled(settings: Settings): Boolean = false
    }
}
