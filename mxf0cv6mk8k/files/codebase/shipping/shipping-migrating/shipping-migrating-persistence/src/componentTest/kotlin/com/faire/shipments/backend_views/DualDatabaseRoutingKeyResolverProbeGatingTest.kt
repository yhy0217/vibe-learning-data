package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DatabaseSelector
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.DualDatabaseRoutingKeyResolver
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.ReadSession
import com.faire.persistence.RoutingTransactor
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.TransactionManager
import com.faire.persistence.Transactor
import com.faire.persistence.TransactorRouter
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.inject.EntitiesModule
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.google.inject.Provides
import com.google.inject.util.Modules
import io.opentracing.util.GlobalTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.Executor

/**
 * Pins the gate itself rather than any one resolver: whether [DualDatabaseRoutingKeyResolver] probes
 * CRDB must follow [ServiceMigrationConfiguration.enableCrdbKeyResolutionProbe]. CRDB has no
 * `shipments` table under this rule, so a probe that does run fails and falls back — which is why
 * the assertion is on which databases [ProbeGatingRoutingKeyResolver.query] was handed, not on the
 * resolved value.
 */
@TagProductArea(ProductArea.SHIPPING)
internal class DualDatabaseRoutingKeyResolverProbeGatingTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withDualDatabaseMode()
        .addExtraModules(
            EntitiesModule(
                DbShippingShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingShipmentView::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbMonolithReplicatedShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbShippingRetailerViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbEasyPostShipment::class,
            ),
            TestDualDbCockroachDbModule(),
            Modules.override(TransactorRouterModule(defaultDatabaseType = DatabaseType.MYSQL))
                .with(SynchronousShadowReadModule),
            DatabaseSelectorModule(),
        )
        .build()

    private object SynchronousShadowReadModule : KAbstractModule() {
        @Provides
        @Singleton
        fun provideRoutingTransactor(
            @MySqlReadWrite mySqlTransactor: Transactor,
            @CrdbReadWrite crdbTransactor: Transactor,
            transactionManager: TransactionManager,
            databaseSelector: ActionScoped<DatabaseSelector>,
            databaseSelectorActionScopeManager: DatabaseSelector.Companion.ActionScopeManager,
        ): RoutingTransactor = TransactorRouter(
            mySqlTransactor = mySqlTransactor,
            crdbTransactor = crdbTransactor,
            transactionManager = transactionManager,
            databaseSelector = databaseSelector,
            databaseSelectorActionScopeManager = databaseSelectorActionScopeManager,
            defaultDatabaseType = DatabaseType.MYSQL,
            tracer = GlobalTracer.get(),
            shadowExecutor = Executor { it.run() },
        )
    }

    @Inject
    private lateinit var resolver: ProbeGatingRoutingKeyResolver

    @Inject
    private lateinit var knobs: ProbeGatingKnobs

    @Test
    fun `skips CRDB entirely when the key resolution probe is disabled`() {
        knobs.probeEnabled = false

        resolver.resolve(listOf(Token.generate<SHIPMENT>()))

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.MYSQL)
    }

    @Test
    fun `probes CRDB before falling back to MySQL when the key resolution probe is enabled`() {
        knobs.probeEnabled = true

        resolver.resolve(listOf(Token.generate<SHIPMENT>()))

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.CRDB, DatabaseType.MYSQL)
    }

    @Test
    fun `shadows a MySQL-only probe against CRDB when shadow reads are enabled`() {
        knobs.probeEnabled = false
        knobs.shadowReadsEnabled = true

        resolver.resolve(listOf(Token.generate<SHIPMENT>()))

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.MYSQL, DatabaseType.CRDB)
    }

    @Test
    fun `does not shadow the MySQL fallback after probing CRDB`() {
        knobs.probeEnabled = true
        knobs.shadowReadsEnabled = true

        resolver.resolve(listOf(Token.generate<SHIPMENT>()))

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.CRDB, DatabaseType.MYSQL)
    }

    @Test
    fun `probes MySQL and shadows it against CRDB while validating`() {
        knobs.rolloutPhase = ServiceMigrationConfiguration.RolloutPhase.VALIDATING

        resolver.resolve(listOf(Token.generate<SHIPMENT>()))

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.MYSQL, DatabaseType.CRDB)
    }

    @Test
    fun `probes CRDB before falling back to MySQL during gradual rollout`() {
        knobs.rolloutPhase = ServiceMigrationConfiguration.RolloutPhase.GRADUAL_ROLLOUT

        resolver.resolve(listOf(Token.generate<SHIPMENT>()))

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.CRDB, DatabaseType.MYSQL)
    }

    @Test
    fun `probes only CRDB and propagates its failure during clean up`() {
        knobs.rolloutPhase = ServiceMigrationConfiguration.RolloutPhase.CLEAN_UP

        assertThatThrownBy { resolver.resolve(listOf(Token.generate<SHIPMENT>())) }
            .isInstanceOf(RuntimeException::class.java)

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.CRDB)
    }

    @Test
    fun `lets a probe override beat the clean up phase`() {
        knobs.rolloutPhase = ServiceMigrationConfiguration.RolloutPhase.CLEAN_UP
        knobs.probeEnabled = false

        resolver.resolve(listOf(Token.generate<SHIPMENT>()))

        assertThat(resolver.queriedDatabases).containsExactly(DatabaseType.MYSQL)
    }

    @Test
    fun `propagates a MySQL failure instead of returning a partial result`() {
        knobs.probeEnabled = true
        resolver.failMySql = true

        assertThatThrownBy { resolver.resolve(listOf(Token.generate<SHIPMENT>())) }
            .isInstanceOf(RuntimeException::class.java)
            .hasMessage("Simulated MySQL failure")
    }
}

@Singleton
private class ProbeGatingKnobs @Inject constructor() : ResettableFake {
    var probeEnabled: Boolean? = null
    var shadowReadsEnabled: Boolean? = null
    var rolloutPhase: ServiceMigrationConfiguration.RolloutPhase? = null

    override fun reset() {
        probeEnabled = null
        shadowReadsEnabled = null
        rolloutPhase = null
    }
}

private class ProbeGatingMigrationConfiguration(
    override val rolloutPhase: RolloutPhase?,
    private val probeEnabled: Boolean?,
    private val shadowReadsEnabled: Boolean?,
) : ServiceMigrationConfiguration<Unit>() {
    override fun enableShadowReads(settings: Settings): Boolean =
        shadowReadsEnabled ?: super.enableShadowReads(settings)

    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean =
        probeEnabled ?: super.enableCrdbKeyResolutionProbe(settings)

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean = false

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean = false

    override fun experimentId(identifier: Unit): ExperimentId = ExperimentId.NONE
}

@Singleton
private class ProbeGatingRoutingKeyResolver @Inject constructor(
    private val knobs: ProbeGatingKnobs,
) : DualDatabaseRoutingKeyResolver<Token<SHIPMENT>, Token<*>>(), ResettableFake {
    override val migrationConfiguration: ServiceMigrationConfiguration<*>
        get() = ProbeGatingMigrationConfiguration(
            rolloutPhase = knobs.rolloutPhase,
            probeEnabled = knobs.probeEnabled,
            shadowReadsEnabled = knobs.shadowReadsEnabled,
        )

    val queriedDatabases: MutableList<DatabaseType> = mutableListOf()
    var failMySql: Boolean = false

    override val productArea: ProductArea = ProductArea.SHIPPING

    override val probeFailureInvariantKeyPrefix: String = "probe-gating-test-resolver"

    override fun reset() {
        queriedDatabases.clear()
        failMySql = false
    }

    override fun query(session: ReadSession, inputs: List<Token<SHIPMENT>>): Map<Token<SHIPMENT>, Token<*>> {
        if (!session.isCockroachDB() && failMySql) {
            throw RuntimeException("Simulated MySQL failure")
        }
        queriedDatabases += if (session.isCockroachDB()) DatabaseType.CRDB else DatabaseType.MYSQL
        return MigratingShipmentViewQueries.findOwnerByShipmentTokens(session, inputs)
    }
}
