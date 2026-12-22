package com.faire.core.event.cerger

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.test.ResettableFake
import com.faire.core.event.BatchEventConsumer
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.GerCerBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Version

/**
 * Records the side effects each consumer version performs, so a test can tell side effects apart from replication.
 */
@Singleton
internal class WidgetSideEffectRecorder @Inject constructor() : ResettableFake {
    private val recorded = mutableListOf<String>()

    val names: List<String>
        get() = recorded.toList()

    fun record(eventNames: Collection<String>) {
        recorded += eventNames
    }

    override fun reset() {
        recorded.clear()
    }
}

/**
 * The consuming service before its rollout: a plain batch consumer that performs side effects and has no replication
 * of any kind. It is compiled against [CerWidgetEvent], so it never sees the replication flag.
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class CerWidgetEventConsumer @Inject constructor(
    private val sideEffectRecorder: WidgetSideEffectRecorder,
) : BatchEventConsumer<CerWidgetEvent> {
    override fun consumeBatch(events: List<CerWidgetEvent>) {
        sideEffectRecorder.record(events.map { it.name })
    }
}

/** The replica row the consuming service gains as part of its rollout. */
@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_cer_ger_rollout_widget_replica")
@Table(name = "test_cer_ger_rollout_widget_replica")
internal class DbCerGerRolloutWidgetReplica internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TEST_TYPE>,
    DbReplicatedEntity<CerGerWidgetEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbCerGerRolloutWidgetReplica>

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var name: String = ""

    internal constructor(token: Token<TEST_TYPE>, name: String, sourceVersion: Long) : this() {
        this.token = token
        this.name = name
        this.sourceVersion = sourceVersion
    }

    override fun sync(event: CerGerWidgetEvent) {
        token = event.token
        name = event.name
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: CerGerWidgetEvent) = Unit
}

/**
 * The consuming service after its rollout: side effects for every record, plus replication for the records that ask
 * for it. It is compiled against [CerGerWidgetEvent].
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class CerGerWidgetEventConsumer @Inject constructor(
    private val sideEffectRecorder: WidgetSideEffectRecorder,
) : GerCerBatchReplicatedExposedEntityEventConsumer<
    DbCerGerRolloutWidgetReplica,
    CerGerWidgetEvent,
    TEST_TYPE,
    >() {
    override val migrationConfiguration: ServiceMigrationConfiguration<*> = CerGerRolloutMigrationConfiguration

    override fun performSideEffects(
        session: WriteSession,
        events: Collection<CerGerWidgetEvent>,
    ) {
        sideEffectRecorder.record(events.map { it.name })
    }
}

/**
 * The consuming service after the CER/GER cutover: a plain classic replicating consumer, the shape the consumer had
 * before generic event replication existed. It is compiled against [CerGerWidgetEvent] but ignores
 * `performCerReplication` entirely — it replicates every event unconditionally.
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class CerReplicatingWidgetEventConsumer @Inject constructor(
    private val sideEffectRecorder: WidgetSideEffectRecorder,
) : BatchReplicatedExposedEntityEventConsumer<DbCerGerRolloutWidgetReplica, CerGerWidgetEvent, TEST_TYPE>() {
    override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<DbCerGerRolloutWidgetReplica>,
        events: Collection<CerGerWidgetEvent>,
    ) {
        sideEffectRecorder.record(events.map { it.name })
    }
}
