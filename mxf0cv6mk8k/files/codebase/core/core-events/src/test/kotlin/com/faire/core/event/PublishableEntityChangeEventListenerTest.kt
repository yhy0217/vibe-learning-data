package com.faire.core.event

import com.faire.common.Token
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DatabaseType
import com.faire.persistence.TransactionManager
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.toId
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostUpdateEvent
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val COMMITTED_VERSION = 2L
private const val INFLATED_IN_MEMORY_VERSION = 3L

/**
 * The cacheable-entity listener bumps a [PublishableEntity]'s in-memory `version` once per `WriteSession` write call,
 * while Hibernate increments the persisted `@Version` column once per UPDATE statement. When several writes coalesce
 * into one UPDATE the in-memory value runs ahead of what gets committed. When the
 * [EventSettings.PUBLISH_COMMITTED_ENTITY_VERSION] setting is on, the published [EntityChangedEventJob] carries
 * the *committed* version (read from `event.state`, like [com.faire.ecl.EntityChangeLogListener]); otherwise it keeps
 * the legacy behavior of publishing the in-memory `entity.version`.
 */
@TagProductArea(ProductArea.EVENTS)
internal class PublishableEntityChangeEventListenerTest {
    private val publishedJobs = mutableListOf<EntityChangedEventJob>()

    private val jobPublisher = mockk<JobPublisher>(relaxed = true) {
        every { publish(any<EntityChangedEventJob>()) } answers { publishedJobs.add(firstArg()) }
    }

    private val testEntity = DbTestPublishableEntity().apply {
        id = 1L.toId()
        token = Token.generate()
        version = INFLATED_IN_MEMORY_VERSION
    }

    private val session = mockk<WriteSession> {
        every { getSerializablePrimaryKey(testEntity) } returns mockk()
        every { databaseType } returns DatabaseType.MYSQL
        every { customTransactorId } returns null
    }

    private val entitySet = TestPublishableEntitySet.create(
        entities = setOf(DbTestPublishableEntity::class.java),
        invariantFactory = mockk(relaxed = true),
    )
    private val transactor = mockk<Transactor> {
        every { joinReadWrite() } returns session
        every { entitySet() } returns entitySet
    }
    private val transactionManager = mockk<TransactionManager> {
        every { getCurrentTransactor() } returns transactor
    }

    private fun listener(toggleEnabled: Boolean) = PublishableEntityChangeEventListener(
        publishingSupport = RealEntityChangedEventPublishingSupport(
            clock = mockk { every { currentDateTime() } returns DateTime(0L) },
            jobPublisherProvider = Provider { jobPublisher },
            env = mockk<Env> { every { isDevOrSandbox } returns false },
            prePublishEventFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf() },
            wireAdapter = Provider { mockk<WireAdapter>() },
            eventPublisher = Provider { mockk<EventPublisher>() },
            primaryKeySerializer = mockk { every { serialize(any()) } returns mockk() },
            settingsProvider = Provider {
                mockk { every { get(EventSettings.PUBLISH_COMMITTED_ENTITY_VERSION) } returns toggleEnabled }
            },
            cerGerReplicationFlagAssigner = CerGerReplicationFlagAssigner(mockk(relaxed = true)),
        ),
        transactionManager = transactionManager,
    )

    @Test
    fun `when toggle on, onPostUpdate publishes the committed version from event state, not the inflated in-memory version`() {
        listener(toggleEnabled = true).onPostUpdate(updateEvent())

        assertThat(publishedVersion()).isEqualTo(COMMITTED_VERSION)
        assertThat(publishedJobs.single().sourceDatabaseType).isEqualTo(DatabaseType.MYSQL)
    }

    @Test
    fun `when toggle on, onPostInsert publishes the committed version from event state, not the inflated in-memory version`() {
        listener(toggleEnabled = true).onPostInsert(insertEvent())

        assertThat(publishedVersion()).isEqualTo(COMMITTED_VERSION)
    }

    @Test
    fun `when toggle off, onPostUpdate publishes the legacy in-memory entity version`() {
        listener(toggleEnabled = false).onPostUpdate(updateEvent())

        assertThat(publishedVersion()).isEqualTo(INFLATED_IN_MEMORY_VERSION)
    }

    @Test
    fun `when toggle off, onPostInsert publishes the legacy in-memory entity version`() {
        listener(toggleEnabled = false).onPostInsert(insertEvent())

        assertThat(publishedVersion()).isEqualTo(INFLATED_IN_MEMORY_VERSION)
    }

    @Test
    fun `when toggle on but the committed version slot is not a Long, falls back to the in-memory version`() {
        // Hibernate should always hand us a Long at the committed @Version index, so this null slot should never occur
        // in production. We mock it anyway to prove that if it ever does, the listener degrades gracefully (logs and
        // falls back to the in-memory version) instead of throwing and failing the write transaction.
        listener(toggleEnabled = true).onPostUpdate(updateEvent(versionSlot = null))

        assertThat(publishedVersion()).isEqualTo(INFLATED_IN_MEMORY_VERSION)
    }

    @Test
    fun `CerGerPublishableEntity-only entities are ignored by the ordinary listener`() {
        val cerGerOnly = object : CerGerPublishableEntity<TestCerGerEvent>, com.faire.persistence.DbEntity {
            override val id = 99L.toId<com.faire.persistence.DbEntity>()
            override val version: Long = 1L
            override fun getEvent(wireAdapter: WireAdapter): TestCerGerEvent {
                return TestCerGerEvent(version = version, performCerReplication = false)
            }
        }

        listener(toggleEnabled = true).onPostUpdate(
            mockk {
                every { entity } returns cerGerOnly
                every { persister.isVersioned } returns true
                every { persister.versionProperty } returns 0
                every { state } returns arrayOf<Any?>(1L)
            },
        )

        assertThat(publishedJobs).isEmpty()
    }

    private fun updateEvent(versionSlot: Any? = COMMITTED_VERSION) = mockk<PostUpdateEvent> {
        every { entity } returns testEntity
        every { persister.isVersioned } returns true
        every { persister.versionProperty } returns 0
        every { state } returns arrayOf(versionSlot)
    }

    private fun insertEvent() = mockk<PostInsertEvent> {
        every { entity } returns testEntity
        every { persister.isVersioned } returns true
        every { persister.versionProperty } returns 0
        every { state } returns arrayOf<Any?>(COMMITTED_VERSION)
    }

    private fun publishedVersion(): Long = publishedJobs.single().entityDescriptors.single().version

    private data class TestCerGerEvent(
        override val version: Long,
        override var performCerReplication: Boolean?,
    ) : GerCerVersionedEntityEvent {
        override fun shardingKey(): String = "test"
    }
}
