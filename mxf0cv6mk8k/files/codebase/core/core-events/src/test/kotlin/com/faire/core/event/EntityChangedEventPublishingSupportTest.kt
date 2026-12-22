package com.faire.core.event

import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.toId
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

/**
 * In dev/sandbox and backfills, [EntityChangedEventPublishingSupport.publish] skips the job queue and emits the event
 * from a post-commit task, reloading the entity so the payload matches what is committed in the database. These tests
 * cover that path: a missing row is a no-op, a reloaded entity that does not implement a publishable contract fails
 * loudly, and a requested `performCerReplication` that the event cannot carry is recorded as an invariant violation.
 */
@TagProductArea(ProductArea.EVENTS)
internal class EntityChangedEventPublishingSupportTest {
    private val publishedEvents = mutableListOf<Event>()
    private val eventPublisher = mockk<EventPublisher> {
        every { publish(any<Event>()) } answers { publishedEvents.add(firstArg()) }
    }

    private val recordedViolationKeys = mutableListOf<String?>()
    private val invariant = mockk<Invariant>(relaxed = true) {
        every {
            recordInvariantViolationWithKey(any<String>(), any<String>(), any(), any(), any())
        } answers {
            recordedViolationKeys += firstArg<String?>()
        }
    }

    private val postCommitTasks = mutableListOf<Runnable>()
    private val session = mockk<WriteSession> {
        every { addPostCommitTask(any(), any()) } answers {
            postCommitTasks += secondArg<Runnable>()
        }
    }

    private val readSession = mockk<ReadSession>()
    private val transactor = mockk<Transactor> {
        every { callPrimaryReadOnly(any(), any<(ReadSession) -> Any?>()) } answers {
            secondArg<(ReadSession) -> Any?>().invoke(readSession)
        }
    }

    private val support = RealEntityChangedEventPublishingSupport(
        clock = mockk { every { currentDateTime() } returns DateTime(0L) },
        jobPublisherProvider = Provider { mockk<JobPublisher>(relaxed = true) },
        env = mockk<Env> { every { isDevOrSandbox } returns true },
        prePublishEventFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf() },
        wireAdapter = Provider { mockk<WireAdapter>() },
        eventPublisher = Provider { eventPublisher },
        primaryKeySerializer = mockk { every { serialize(any()) } returns mockk() },
        settingsProvider = Provider { mockk(relaxed = true) },
        cerGerReplicationFlagAssigner = CerGerReplicationFlagAssigner(
            invariantFactory = mockk { every { create(any<Logger>()) } returns invariant },
        ),
    )

    @Test
    fun `when the entity is gone by post-commit time, nothing is published`() {
        stubReload(readSession, null)

        publishAndRunPostCommitTask(prepared(DbTestPlainEntity::class))

        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `when the reloaded entity does not implement a publishable contract, publishing fails`() {
        stubReload(readSession, DbTestNonPublishableEntity())

        assertThatThrownBy { publishAndRunPostCommitTask(prepared(DbTestNonPublishableEntity::class)) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining(DbTestNonPublishableEntity::class.qualifiedName)

        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `when performCerReplication is requested, it is assigned on a GerCer event`() {
        stubReload(readSession, DbTestCerGerEntity())

        publishAndRunPostCommitTask(prepared(DbTestCerGerEntity::class, performCerReplication = true))

        val event = publishedEvents.single() as GerCerVersionedEntityEvent
        assertThat(event.performCerReplication).isTrue()
        assertThat(recordedViolationKeys).isEmpty()
    }

    @Test
    fun `when performCerReplication is requested but the event cannot carry it, an invariant violation is recorded`() {
        stubReload(readSession, DbTestPlainEntity())

        publishAndRunPostCommitTask(prepared(DbTestPlainEntity::class, performCerReplication = true))

        assertThat(publishedEvents).hasSize(1)
        assertThat(recordedViolationKeys)
            .containsExactly(CerGerReplicationFlagAssigner.FLAG_UNSUPPORTED_EVENT_KEY)
    }

    @Test
    fun `when performCerReplication is not requested, a plain publishable event is published as is`() {
        stubReload(readSession, DbTestPlainEntity())

        publishAndRunPostCommitTask(prepared(DbTestPlainEntity::class))

        assertThat(publishedEvents).hasSize(1)
        assertThat(recordedViolationKeys).isEmpty()
    }

    private fun publishAndRunPostCommitTask(prepared: PreparedEntityChangedEvent) {
        support.publish(session = session, prepared = prepared, transactor = transactor)
        postCommitTasks.single().run()
    }

    private fun stubReload(session: ReadSession, entity: DbEntity?) {
        every {
            session.get(any<KClass<out DbEntity>>(), any<SerializablePrimaryKey<out DbEntity>>())
        } returns entity
    }

    private fun prepared(
        entityClass: KClass<out DbEntity>,
        performCerReplication: Boolean? = null,
    ) = PreparedEntityChangedEvent(
        job = EntityChangedEventJob(
            entityDescriptors = setOf(
                EntityDescriptor(
                    id = 1L.toId<DbEntity>(),
                    version = 1L,
                    serializedPrimaryKey = mockk(),
                    performCerReplication = performCerReplication,
                ),
            ),
            entityTableName = "test_entities",
            entityChangedAt = DateTime(0L),
        ),
        entityClass = entityClass,
        primaryKey = mockk(),
    )

    private class DbTestNonPublishableEntity : DbEntity {
        override val id: Id<DbTestNonPublishableEntity> = 1L.toId()
    }

    private class DbTestPlainEntity : DbEntity, PublishableEntity<TestPlainEvent> {
        override val id: Id<DbTestPlainEntity> = 1L.toId()
        override val version: Long = 1L
        override fun getEvent(wireAdapter: WireAdapter): TestPlainEvent = TestPlainEvent()
    }

    private class DbTestCerGerEntity : DbEntity, CerGerPublishableEntity<TestCerGerEvent> {
        override val id: Id<DbTestCerGerEntity> = 1L.toId()
        override val version: Long = 1L
        override fun getEvent(wireAdapter: WireAdapter): TestCerGerEvent {
            return TestCerGerEvent(version = version, performCerReplication = false)
        }
    }

    private data class TestPlainEvent(val name: String = "test") : Event {
        override fun shardingKey(): String = name
    }

    private data class TestCerGerEvent(
        override val version: Long,
        override var performCerReplication: Boolean?,
    ) : GerCerVersionedEntityEvent {
        override fun shardingKey(): String = "test"
    }
}
