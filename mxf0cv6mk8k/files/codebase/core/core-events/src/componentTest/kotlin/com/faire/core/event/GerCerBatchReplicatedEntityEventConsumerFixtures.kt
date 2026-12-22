package com.faire.core.event

import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.ServiceMigrationConfiguration.RolloutPhase
import com.faire.persistence.WriteSession
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class GerCerConsumerTestRolloutPhase @Inject constructor() : ResettableFake {
    var value: RolloutPhase? = null

    override fun reset() {
        value = null
    }
}

private class GerCerConsumerTestMigrationConfiguration(
    override val rolloutPhase: RolloutPhase?,
) : ServiceMigrationConfiguration<Unit>() {

    override fun useCrdb(settings: Settings, experimentId: ExperimentId): Boolean = false

    override fun experimentId(identifier: Unit): ExperimentId = ExperimentId.NONE
}

@Singleton
internal class GerCerSideEffectRecorder @Inject constructor() {
    var invocationCount: Int = 0
    var lastEventCount: Int = 0
    var lastEvents: List<TestMigratingPublishableEntityEvent> = listOf()

    fun record(events: Collection<TestMigratingPublishableEntityEvent>) {
        invocationCount++
        lastEventCount = events.size
        lastEvents = events.toList()
    }

    fun reset() {
        invocationCount = 0
        lastEventCount = 0
        lastEvents = listOf()
    }
}

@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class TestGerCerMigratingPublishableEntityEventConsumer @Inject constructor(
    private val sideEffectRecorder: GerCerSideEffectRecorder,
    private val rolloutPhase: GerCerConsumerTestRolloutPhase,
) : GerCerBatchReplicatedExposedEntityEventConsumer<
    DbTestMigratingPublishableEntity,
    TestMigratingPublishableEntityEvent,
    TEST_TYPE,
    >() {
    override val migrationConfiguration: ServiceMigrationConfiguration<*>
        get() = GerCerConsumerTestMigrationConfiguration(rolloutPhase.value)

    override fun performSideEffects(
        session: WriteSession,
        events: Collection<TestMigratingPublishableEntityEvent>,
    ) {
        sideEffectRecorder.record(events)
    }
}
