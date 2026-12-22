package com.faire.shipping

import com.faire.core.env.ConfigVars
import com.faire.core.env.SystemVars
import com.faire.core.event.integration.BackendEventProcessingApiCallerModule
import com.faire.core.http.OkHttpClientModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.fulfillment.client.BackendShipmentFulfillmentClientModule
import com.faire.misk.DeploymentContext
import com.faire.misk.FaireMiskServiceModule
import com.faire.misk.authentication.ExternalServiceAuthModule
import com.faire.misk.persistence.FaireMiskDualDbModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_ONLY_VIA_JWT
import com.faire.persistence.CrdbDefaultCustomTransactorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.GerMigrationConfigurationInstall
import com.faire.persistence.HibernateEncryptionModule
import com.faire.persistence.MigratingEntityValidatorConfigKey
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ship_with_faire.ShipWithFaireAvailabilityServicesOverrideWriter
import com.faire.shipping.dtf_invoices.persistence.entities.ShippingDtfInvoiceCostEntitiesModule
import com.faire.shipping.fulfillment.FakeFulfillmentVendorPushModule
import com.faire.shipping.fulfillment.FulfillmentModule
import com.faire.shipping.fulfillment.ProductionFulfillmentVendorPushModule
import com.faire.shipping.fulfillment.ShippingShipbobModule
import com.faire.shipping.migrations.infra.FaireOwnedShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.FulfillmentInboundShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.FulfillmentOrderShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.ProductTokenShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration
import com.faire.shipping.migrations.infra.ThirdPartyBillingShippingDbMigrationConfiguration
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.ShippingPalletBrandEligibilityEntitiesModule
import com.faire.shipping.pallet_shipping.persistence.retailer_preferences.ShippingRetailerPalletPreferenceEntitiesModule
import com.faire.shipping.persistence.ShippingCrdbReplicationModule
import com.faire.shipping.persistence.ShippingProductReplicationEntitiesModule
import com.faire.shipping.persistence.ShippingProductReplicationModule
import com.faire.shipping.ship_with_faire.ShippingReadOnlyShipWithFaireAvailabilityServicesOverrideWriter
import com.faire.vendor.dhl.FakeShippingDhlModule
import com.faire.vendor.dhl.ShippingDhlModule
import com.faire.vendor.easypost.modules.EasyPostModule
import com.faire.vendor.easypost.modules.FakeEasyPostModule
import com.faire.vendor.fedex.FakeShippingFedExModule
import com.faire.vendor.fedex.ShippingFedExModule
import com.faire.vendor.portkey.PortkeyModule
import com.faire.vendor.sapient.modules.SapientModule
import com.faire.vendor.shipbob.CoreShipbobModule
import com.faire.vendor.ups.FakeShippingUpsModule
import com.faire.vendor.ups.ShippingUpsModule
import com.faire.vendor.usps.FakeShippingUspsModule
import com.faire.vendor.usps.ShippingUspsModule
import misk.config.ConfigModule

internal class ShippingModule(
    private val deploymentContext: DeploymentContext,
    private val config: ShippingAppConfig,
    private val configVars: ConfigVars = SystemVars(),
) : KAbstractModule() {

    override fun configure() {
        install(ConfigModule.create(SHIPPING_APP_NAME, config))
        install(ExternalServiceAuthModule())
        install(
            FaireMiskServiceModule(
                deploymentContext = deploymentContext,
                webConfig = config.web,
                serviceName = SHIPPING_APP_NAME,
                sessionsMode = READ_ONLY_VIA_JWT,
                installNoopStringTranslator = false,
                installTaskPersistenceAndMonitoring = true,
                useTickedJobsInStagingAndProd = true,
            ),
        )
        install(
            FaireMiskDualDbModule(
                migrationResourcePath = SHIPPING_CRDB_MIGRATION_PATH,
                configVars = configVars,
                defaultDatabaseType = DatabaseType.MYSQL,
                gerMigrationConfigurations = listOf(
                    GerMigrationConfigurationInstall(
                        configuration = FaireOwnedShippingDbMigrationConfiguration,
                        queueName = "ger-replication-faire-owned",
                    ),
                    GerMigrationConfigurationInstall(
                        configuration = FulfillmentInboundShippingDbMigrationConfiguration,
                        queueName = "ger-replication-fulfillment-inbound",
                    ),
                    GerMigrationConfigurationInstall(
                        configuration = FulfillmentOrderShippingDbMigrationConfiguration,
                        queueName = "ger-replication-fulfillment-order",
                    ),
                    GerMigrationConfigurationInstall(
                        configuration = MainShippingDbMigrationConfiguration,
                        queueName = "ger-replication-main-shipping",
                    ),
                    GerMigrationConfigurationInstall(
                        configuration = ProductTokenShippingDbMigrationConfiguration,
                        queueName = "ger-replication-product-token",
                    ),
                    GerMigrationConfigurationInstall(
                        configuration = ScheduledPickupShippingDbMigrationConfiguration,
                        queueName = "ger-replication-scheduled-pickup",
                    ),
                    GerMigrationConfigurationInstall(
                        configuration = ThirdPartyBillingShippingDbMigrationConfiguration,
                        queueName = "ger-replication-third-party-billing",
                    ),
                ),
                installReadValidator = configVars.getBoolean(
                    MigratingEntityValidatorConfigKey.ENABLE_MIGRATING_ENTITY_READ_VALIDATOR,
                ),
            ),
        )
        install(ShippingCrdbReplicationModule)
        install(ShippingProductReplicationModule)
        install(CrdbDefaultCustomTransactorModule(registerAsCrdbTransactorForFrameworks = false))
        install(ShippingDtfInvoiceCostEntitiesModule)
        install(ShippingPalletBrandEligibilityEntitiesModule)
        install(ShippingProductReplicationEntitiesModule)
        install(ShippingRetailerPalletPreferenceEntitiesModule)
        install(HibernateEncryptionModule)
        install(ShippingCommonModule())
        install(ShippingCommonCrdbModule)
        bind<ShipWithFaireAvailabilityServicesOverrideWriter>()
            .to<ShippingReadOnlyShipWithFaireAvailabilityServicesOverrideWriter>()
        install(PortkeyModule(SHIPPING_APP_NAME))
        install(OkHttpClientModule)
        install(SapientModule)
        install(CoreShipbobModule)
        install(ShippingShipbobModule)
        install(FulfillmentModule)
        if (deploymentContext.deployment.isProduction) {
            install(ProductionFulfillmentVendorPushModule)
        } else {
            install(FakeFulfillmentVendorPushModule)
        }
        install(BackendShipmentFulfillmentClientModule(config.faire_api))
        install(BackendEventProcessingApiCallerModule(faireApiConfig = config.faire_api))
        if (deploymentContext.containerType.isDevOrSandbox()) {
            install(FakeEasyPostModule)
            install(FakeShippingDhlModule)
            install(FakeShippingUpsModule)
            install(FakeShippingUspsModule)
            install(FakeShippingFedExModule)
        } else {
            install(EasyPostModule)
            install(ShippingDhlModule)
            install(ShippingUpsModule)
            install(ShippingUspsModule)
            install(ShippingFedExModule)
        }
        install(ShippingEmailModule(config))
    }

    companion object {
        internal const val SHIPPING_APP_NAME = "shipping"
    }
}
