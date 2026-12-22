package com.faire.shipping

import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.core.inject.DefaultEmptyOptionalSeedDataTransformer
import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.fulfillment.client.FakeBackendShipmentFulfillmentClientModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.misk.validation.ValidationModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.owned_tokens.OwnedTokenModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.DatabaseType
import com.faire.persistence.GerReplicationListenerModule
import com.faire.persistence.MigratingEntityWriteValidatorModule
import com.faire.persistence.ProbeOnlyTransactor
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.TestDualDbCockroachDbSchemaOwnerModule
import com.faire.persistence.TestMySqlModule
import com.faire.persistence.TestTransactorRouterModule
import com.faire.persistence.Transactor
import com.faire.persistence.UnsafeTransactorModule
import com.faire.persistence.schema_validators.BackendMySqlSchemaValidatorSuppressionsModule
import com.faire.persistence.schema_validators.CockroachDbSchemaValidatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ship_with_faire.ShipWithFaireAvailabilityServicesOverrideWriter
import com.faire.shipping.ShippingModule.Companion.SHIPPING_APP_NAME
import com.faire.shipping.backend_views.TestShippingShipWithFaireAvailabilityServicesOverrideWriter
import com.faire.shipping.dtf_invoices.persistence.entities.ShippingDtfInvoiceCostEntitiesModule
import com.faire.shipping.fulfillment.FakeFulfillmentModule
import com.faire.shipping.fulfillment.FakeShippingShipbobModule
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.ShippingPalletBrandEligibilityEntitiesModule
import com.faire.shipping.pallet_shipping.persistence.retailer_preferences.ShippingRetailerPalletPreferenceEntitiesModule
import com.faire.shipping.persistence.ShippingProductReplicationEntitiesModule
import com.faire.shipping.users.ShippingUserTesterModule
import com.faire.vendor.dhl.FakeShippingDhlModule
import com.faire.vendor.easypost.modules.FakeEasyPostModule
import com.faire.vendor.fedex.FakeShippingFedExModule
import com.faire.vendor.portkey.FakePortkeyModule
import com.faire.vendor.sapient.modules.FakeSapientModule
import com.faire.vendor.ups.FakeShippingUpsModule
import com.faire.vendor.usps.FakeShippingUspsModule
import com.google.inject.util.Modules
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.inject.ReusableTestModule
import misk.scope.SeedDataTransformer
import wisp.deployment.TESTING
import javax.servlet.http.HttpServletRequest

class TestShippingAppModule(
    private val installEmptyHttpServletRequestTransformer: Boolean = false,
    private val db: TestDb = TestDb.fromEnv(),
    private val useProbeOnlyMysqlTransactor: Boolean = false,
) : ReusableTestModule() {
    override fun configure() {
        install(TestShippingAppCommonModule(installEmptyHttpServletRequestTransformer))
        when (db) {
            TestDb.MYSQL -> {
                install(TestShippingMySqlDatabaseModule)
                install(TestShippingMySqlCrdbDefaultCustomAliasModule)
            }
            TestDb.CRDB -> {
                install(TestShippingCrdbDatabaseModule(useProbeOnlyMysqlTransactor))
                install(ShippingCommonCrdbModule)
                install(TestShippingFulfillmentFakesModule)
                install(TestCrdbDefaultCustomModuleAddOn)
            }
        }
        install(TestShippingPersistenceModule(db))
    }
}

/**
 * Shipping code that has moved off dual-database routing injects `@CrdbDefaultCustom Transactor`. The MySQL run of a
 * test has no CockroachDB, so it aliases that transactor to the default (MySQL) one. The CRDB run binds the real
 * custom transactor, which is what catches an entity missing from its registration.
 */
private object TestShippingMySqlCrdbDefaultCustomAliasModule : KAbstractModule() {
    override fun configure() {
        bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
    }
}

class TestShippingCrdbAppModule(
    private val installEmptyHttpServletRequestTransformer: Boolean = false,
    private val useProbeOnlyMysqlTransactor: Boolean = false,
) : ReusableTestModule() {
    override fun configure() {
        install(TestShippingAppCommonModule(installEmptyHttpServletRequestTransformer))
        install(TestShippingCrdbDatabaseModule(useProbeOnlyMysqlTransactor))
        install(TestShippingPersistenceModule(TestDb.CRDB))
        install(ShippingCommonCrdbModule)
        install(TestShippingFulfillmentFakesModule)
        install(TestCrdbDefaultCustomModuleAddOn)
    }
}

private class TestShippingAppCommonModule(
    private val installEmptyHttpServletRequestTransformer: Boolean,
) : KAbstractModule() {
    override fun configure() {
        val config = MiskConfig.load<ShippingAppConfig>(SHIPPING_APP_NAME, TESTING)
        install(ConfigModule.create(SHIPPING_APP_NAME, config))
        install(OwnedTokenModule)
        install(ValidationModule())
        install(
            BaseFaireMiskTestModule(
                serviceName = SHIPPING_APP_NAME,
                webConfig = config.web,
                installJobPublisher = true,
                installSettings = true,
                installExecutorJobPublisher = true,
                installNoopStringTranslator = false,
            ),
        )

        install(ShippingCommonModule())
        install(BackendMySqlSchemaValidatorSuppressionsModule)

        // DatabaseSelectorModule is installed unconfigured (defaultDatabaseType = MYSQL) by
        // ShippingMigratingCommonModule, itself installed by ShippingCommonModule, and deliberately
        // left that way here (attempts to wrap the whole ShippingCommonModule() graph in
        // Modules.override to flip it broke unrelated InstallOnceModule dedup elsewhere in the
        // graph — e.g. duplicate Gson bindings). That default only matters within an action scope
        // when no code in the current scope has called migratingEntityRouter.route(...) for the
        // entity's specific migration family yet. A production job/task handler that queries an
        // entity without routing its migration family is a real routing-completeness gap — this
        // test harness should surface it as a failure, not paper over it by changing the default
        // database.
        // Production installs this via FaireMiskDualDbModule's GER install; mirror it so CerGer publishable
        // entities publish their events in tests.
        install(GerReplicationListenerModule())
        install(InitializingServiceModule<TestMigratorService>())
        install(FakeEasyPostModule)
        install(FakeShippingDhlModule)
        install(FakeShippingUpsModule)
        install(FakeShippingUspsModule)
        install(FakeShippingFedExModule)
        install(FakePortkeyModule)
        install(FakeSapientModule)
        install(FakeOkHttpClientModule)
        install(TestShippingHttpClientBuilderModule)
        install(TestShippingEmailModule)
        install(ShippingUserTesterModule)

        bind<CapabilitiesClient>().to<FakeCapabilitiesClient>()
        bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
        bind<ShipWithFaireAvailabilityServicesOverrideWriter>()
            .to<TestShippingShipWithFaireAvailabilityServicesOverrideWriter>()

        if (installEmptyHttpServletRequestTransformer) {
            bindSet<SeedDataTransformer> {
                toInstance(object : DefaultEmptyOptionalSeedDataTransformer<HttpServletRequest>() {})
            }
        }
    }
}

private object TestShippingFulfillmentFakesModule : KAbstractModule() {
    override fun configure() {
        install(FakeShippingShipbobModule)
        install(FakeFulfillmentModule)
        install(FakeBackendShipmentFulfillmentClientModule)
    }
}

private object TestShippingMySqlDatabaseModule : KAbstractModule() {
    override fun configure() {
        install(
            TestMySqlModule(
                SHIPPING_APP_NAME,
                migrationResourcePath = "db/migration/com/faire/backend",
            ),
        )
        install(MigratingEntityWriteValidatorModule)
        // MySQL-only integration tests have no CRDB transactor; alias @CrdbReadWrite to MySQL
        // so ShipmentRoutingKeyResolver and other dual-DB-aware code is constructible.
        install(InterimCrdbTransactorModule)
    }
}

private class TestShippingCrdbDatabaseModule(
    private val useProbeOnlyMysqlTransactor: Boolean,
) : KAbstractModule() {
    override fun configure() {
        // Mirror FaireMiskDualDbModule's shape but flip schema ownership to CRDB: MySQL
        // infra stays installed (TransactorRouterModule needs both sides), while CRDB owns
        // Flyway, the unqualified SessionFactory, and TestDatabaseResetter instead of MySQL.
        //
        // Both base modules install TransactorBaseModule (once via BaseMySqlInfraModule,
        // once via BaseCockroachDbInfraModule); it's InstallOnceModule so that alone dedupes
        // fine. But TransactorBaseModule's InternalWriteSessionFactory binding conflicts with
        // UnsafeTransactorModule's rebind of the same key (needed by CockroachDbSchemaValidatorModule's
        // validators) — override rather than reimplement UnsafeTransactor (mirrors
        // TestCockroachDbModule's own single-DB CRDB wiring for the same conflict). Both bases
        // must be overridden in a single Modules.override(...) call: splitting it into two
        // separate calls computes each override in isolation, so the *other* base's untouched
        // TransactorBaseModule copy still collides with UnsafeTransactorModule in the merged graph.
        install(
            Modules.override(
                // installSchemaValidators = false: MySqlSchemaValidatorModule's
                // validators (e.g. NoLargeDataTypes) query MySQL-flavored
                // information_schema columns (column_type, character_set_name) that
                // don't exist on CRDB. Both databases' validators would otherwise land
                // in the same unqualified Set<SchemaValidator> multibinder that
                // CockroachSchemaValidator.validate() runs against the CRDB migration
                // DataSource.
                TestMySqlModule(
                    SHIPPING_APP_NAME,
                    dualDatabaseMode = true,
                    installSchemaValidators = false,
                    migrationResourcePath = SHIPPING_CRDB_MIGRATION_PATH,
                ),
                TestDualDbCockroachDbModule(),
            ).with(
                TestDualDbCockroachDbSchemaOwnerModule,
                UnsafeTransactorModule,
            ),
        )
        install(CockroachDbSchemaValidatorModule)
        install(ShippingCockroachDbSchemaValidatorSuppressionsModule)
        install(ShippingDtfInvoiceCostEntitiesModule)
        install(ShippingPalletBrandEligibilityEntitiesModule)
        install(ShippingProductReplicationEntitiesModule)
        install(ShippingRetailerPalletPreferenceEntitiesModule)
        install(
            TestTransactorRouterModule(
                testMode = DatabaseType.CRDB,
                stubTransactor = if (useProbeOnlyMysqlTransactor) {
                    ProbeOnlyTransactor::class
                } else {
                    null
                },
            ),
        )
        // MySQL never runs Flyway in this mode (only CRDB does, above), so its schema stays
        // permanently empty here. That's deliberate: any query that mistakenly routes to
        // MySQL — a routing-completeness bug this mode exists to catch — fails loudly with
        // "table doesn't exist" instead of silently succeeding against the wrong database.
        // A CRDB-mode test passing is therefore direct evidence its queries actually ran
        // against CockroachDB, not MySQL.
        // Routing to shipping entities is decided per-row by DatabaseSelector from each
        // *_USE_CRDB rollout setting (see MigratingEntityRouter); testMode above
        // only covers calls made outside an action scope. Force every family to 100% CRDB
        // so ingress points that call migratingEntityRouter.route(...) route there too.
        install(InitializingServiceModule<ForceShippingCrdbRolloutService>())
    }
}
