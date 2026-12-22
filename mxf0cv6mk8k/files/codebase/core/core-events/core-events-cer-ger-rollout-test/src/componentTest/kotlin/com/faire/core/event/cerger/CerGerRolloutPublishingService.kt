package com.faire.core.event.cerger

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData
import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.GerCerVersionedEntityEvent
import com.faire.core.event.PublishableEntity
import com.faire.core.event.VersionedEntityEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.GerMode
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.Id
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.ServiceMigrationConfiguration.MigratingEntity
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Version

/**
 * The stream name is the same before and after the rollout, which is what lets either version of the publishing
 * service be read by either version of the consuming service.
 */
private const val CER_GER_ROLLOUT_STREAM_NAME = "test-cer-ger-rollout-widgets"

/** The event the publishing service emits before its rollout. It has no notion of who owns replication. */
@EventStreamName(CER_GER_ROLLOUT_STREAM_NAME)
internal data class CerWidgetEvent(
    val name: String,
    override val token: Token<TEST_TYPE>,
    override val version: Long,
) : VersionedEntityEvent, ExposedEntityEvent<TEST_TYPE> {
    override fun shardingKey(): String = token.id
}

/**
 * The event the publishing service emits after its rollout.
 *
 * The default matters: a record written by the pre-rollout publisher has no `perform_cer_replication` field, and the
 * consuming service applies this default when it reads one. False keeps the post-rollout consumer side-effects-only,
 * which is what the pre-rollout consumer did.
 */
@EventStreamName(CER_GER_ROLLOUT_STREAM_NAME)
internal data class CerGerWidgetEvent(
    val name: String,
    override val token: Token<TEST_TYPE>,
    override val version: Long,
    override var performCerReplication: Boolean? = false,
) : GerCerVersionedEntityEvent, ExposedEntityEvent<TEST_TYPE> {
    override fun shardingKey(): String = token.id
}

/**
 * [GerMode] for [CerGerRolloutMigrationConfiguration], overridable per test via
 * `configVars.overrideParsedConfigValue(CerGerRolloutConfigKey.GER_MODE, ...)`.
 * [com.faire.persistence.FairePersistenceTestRule] resets this automatically before each test.
 */
internal enum class CerGerRolloutConfigKey(private val data: ConfigKeyData) : ConfigKey by data {
    GER_MODE(ConfigKeyData(defaultValue = "ENABLED_FULL")),
}

internal object CerGerRolloutMigrationConfiguration : ServiceMigrationConfiguration<Unit>() {
    override val rolloutPhase: RolloutPhase = RolloutPhase.SETTING_UP

    override fun enableShadowReads(settings: Settings): Boolean = false

    override fun enableCrdbKeyResolutionProbe(settings: Settings): Boolean = false

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean = false

    override fun useCrdbForUnkeyedLookups(settings: Settings): Boolean = false

    override fun experimentId(identifier: Unit): ExperimentId = ExperimentId.NONE

    override fun gerMode(configVars: ConfigVars): GerMode = configVars.getParsed<_, GerMode>(CerGerRolloutConfigKey.GER_MODE)

    override val gerReplicationJobType: GerReplicationJobType = CerGerRolloutEntityReplicationJobType

    /** Marker interface so implementing entities inherit [configuration] instead of declaring it themselves. */
    interface RolloutMigratingEntity : MigratingEntity {
        override val configuration: ServiceMigrationConfiguration<*>
            get() = CerGerRolloutMigrationConfiguration
    }
}

/** The source row before the rollout: an ordinary [PublishableEntity] handled by the custom event replication listener. */
@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_cer_rollout_widget")
@Table(name = "test_cer_rollout_widget")
internal class DbCerRolloutWidget internal constructor() :
    DbTimestampedEntity(),
    PublishableEntity<CerWidgetEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbCerRolloutWidget>

    @Column(updatable = false, nullable = false)
    lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    override var version: Long = 0

    @Column
    var name: String = ""

    internal constructor(token: Token<TEST_TYPE>, name: String) : this() {
        this.token = token
        this.name = name
    }

    override fun getEvent(wireAdapter: WireAdapter): CerWidgetEvent {
        return CerWidgetEvent(name = name, token = token, version = version)
    }
}

/**
 * The source row after the rollout: a [CerGerPublishableEntity], so the custom event replication listener ignores it
 * and the generic event replication listener publishes the event instead, stamped with `performCerReplication = false`
 * because generic event replication now owns the row.
 */
@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_cer_ger_rollout_widget")
@Table(name = "test_cer_ger_rollout_widget")
internal class DbCerGerRolloutWidget internal constructor() :
    DbTimestampedEntity(),
    CerGerPublishableEntity<CerGerWidgetEvent>,
    CerGerRolloutMigrationConfiguration.RolloutMigratingEntity {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbCerGerRolloutWidget>

    @Column(updatable = false, nullable = false)
    lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    override var version: Long = 0

    @Column
    var name: String = ""

    internal constructor(token: Token<TEST_TYPE>, name: String) : this() {
        this.token = token
        this.name = name
    }

    override fun writeEnforcementEnabled(settings: Settings): Boolean = false

    override fun writeEnforcementThrowsOnViolation(settings: Settings): Boolean = false

    override fun checkTargetDatabase(settings: Settings, dbType: DatabaseType): String? = null

    override fun getEvent(wireAdapter: WireAdapter): CerGerWidgetEvent {
        return CerGerWidgetEvent(name = name, token = token, version = version)
    }
}
