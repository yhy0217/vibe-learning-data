package com.faire.core.event

import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class TestConfigurableBatchReplicatedEntityEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestMigratingPublishableEntity,
        TestMigratingPublishableEntityEvent,
        TEST_TYPE,
        >() {
    val steps: MutableList<String> = mutableListOf()
    var preFilterPredicate: (TestMigratingPublishableEntityEvent) -> Boolean = { true }
    var shouldConsumePredicate: (TestMigratingPublishableEntityEvent) -> Boolean = { true }
    var customWinnerSelector:
        ((List<TestMigratingPublishableEntityEvent>) -> TestMigratingPublishableEntityEvent)? = null
    var failInTransaction: Boolean = false
    var beforeUpdateWinners: List<TestMigratingPublishableEntityEvent> = listOf()
    var afterCommitWinners: List<TestMigratingPublishableEntityEvent> = listOf()

    fun reset() {
        steps.clear()
        preFilterPredicate = { true }
        shouldConsumePredicate = { true }
        customWinnerSelector = null
        failInTransaction = false
        beforeUpdateWinners = listOf()
        afterCommitWinners = listOf()
    }

    override fun preFilter(
        events: List<TestMigratingPublishableEntityEvent>,
    ): List<TestMigratingPublishableEntityEvent> {
        steps.add("preFilter")
        return events.filter(preFilterPredicate)
    }

    override fun shouldConsume(event: TestMigratingPublishableEntityEvent): Boolean {
        return shouldConsumePredicate(event)
    }

    override fun pickWinner(
        events: List<TestMigratingPublishableEntityEvent>,
    ): TestMigratingPublishableEntityEvent {
        return customWinnerSelector?.invoke(events) ?: super.pickWinner(events)
    }

    override fun beforeUpdate(winners: List<TestMigratingPublishableEntityEvent>) {
        steps.add("beforeUpdate")
        beforeUpdateWinners = winners
    }

    override fun onCreatedOrUpdatedEntity(
        session: WriteSession,
        dbEntity: DbTestMigratingPublishableEntity,
        event: TestMigratingPublishableEntityEvent,
    ) {
        steps.add("transaction")
        if (failInTransaction) {
            throw IllegalStateException("Simulated transaction failure")
        }
    }

    override fun afterCommit(winners: List<TestMigratingPublishableEntityEvent>) {
        steps.add("afterCommit")
        afterCommitWinners = winners
    }
}

@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class TestRawBatchReplicatedEntityEventConsumer @Inject constructor() :
    RawBatchReplicatedExposedEntityEventConsumer<
        DbTestMigratingPublishableEntity,
        TestMigratingPublishableEntityEvent,
        TEST_TYPE,
        >() {
    var failInTransaction: Boolean = false

    fun reset() {
        failInTransaction = false
    }

    override fun onCreatedOrUpdatedEntity(
        session: WriteSession,
        dbEntity: DbTestMigratingPublishableEntity,
        event: TestMigratingPublishableEntityEvent,
    ) {
        if (failInTransaction) {
            throw IllegalStateException("Simulated raw consumer failure")
        }
    }
}
