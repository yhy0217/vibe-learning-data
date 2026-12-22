package com.faire.core.event

import app.cash.backfila.embedded.Backfila
import com.faire.address.Country
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.bindDbEntity
import com.faire.persistence.createYawnCriteria
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import javax.persistence.Table
import kotlin.reflect.full.findAnnotation

@TagProductArea(ProductArea.PRODUCTS_API)
internal class MakeMigratingPublishableEntityVersionGtSourceVersionBackfillTest {
    @get:Rule
    var rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            RealEventPublisherModule(),
            DefaultSettingsModule(),
            TestJobPublisherModule(),
            FakeFaireBackfilaModule,
            BaseGsonTypeAdapterModule(),
            NoopStringTranslatorModule,
            TestPublishableEntityBackfillModule,
            object : KAbstractModule() {
                override fun configure() {
                    binder().bindDbEntity<DbTestMigratingPublishableEntity>()
                    binder().bindDbEntity<DbTestImage>()
                    install(PublishableEntityModule<DbTestMigratingPublishableEntity>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    lateinit var entityToken: Token<TEST_TYPE>

    @Before
    fun setup() {
        entityToken = transactor.callPrimary { session ->
            val entity = createEntity(session, "Test 1")
            MakeMigratingPublishableEntityVersionGtSourceVersionBackfill.forceUpdateVersion(session, entity, 1001)
            forceUpdateSourceVersion(session, entity, 2000)
            entity.token
        }

        transactor.callPrimary { session ->
            val dbEntity = getDbEntity(session, entityToken)
            assertThat(dbEntity.version).isEqualTo(1001)
            assertThat(dbEntity.sourceVersion).isEqualTo(2000)
        }

        eventBus.clearAllEvents()
    }

    @Test
    @RunJobs
    fun `wet run sets version gt source_version`() {
        backfila.runBackfill<MakeMigratingPublishableEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestMigratingPublishableEntity::class.qualifiedName!!,
                shouldEmitEvents = true,
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val dbEntity = getDbEntity(session, entityToken)
            assertThat(dbEntity.version).isEqualTo(2000 + 1)
            assertThat(dbEntity.sourceVersion).isEqualTo(2000)
        }

        assertThat(eventBus.takeEvents<TestMigratingPublishableEntityEvent>()).singleElement()
            .satisfies { event ->
                assertThat(event.token).isEqualTo(entityToken)
                assertThat(event.version).isEqualTo(2001)
            }
    }

    @Test
    @RunJobs
    fun `wet run sets version gt source_version if updated_at gt requested`() {
        val now = clock.currentDateTime()

        // expect no change
        backfila.runBackfill<MakeMigratingPublishableEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestMigratingPublishableEntity::class.qualifiedName!!,
                updatedAt = clock.currentDateTime().plusHours(1).toString(),
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val dbEntity = getDbEntity(session, entityToken)
            assertThat(dbEntity.version).isEqualTo(1001)
            assertThat(dbEntity.sourceVersion).isEqualTo(2000)
        }

        // use date time including the updates from setup
        backfila.runBackfill<MakeMigratingPublishableEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestMigratingPublishableEntity::class.qualifiedName!!,
                updatedAt = now.toString(),
                shouldEmitEvents = true,
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val dbEntity = getDbEntity(session, entityToken)
            assertThat(dbEntity.version).isEqualTo(2001)
            assertThat(dbEntity.sourceVersion).isEqualTo(2000)
        }

        assertThat(eventBus.takeEvents<TestMigratingPublishableEntityEvent>()).singleElement()
            .satisfies { event ->
                assertThat(event.token).isEqualTo(entityToken)
                assertThat(event.version).isEqualTo(2001)
            }
    }

    @Test
    @RunJobs
    fun `no events emitted if param is false`() {
        val now = clock.currentDateTime()
        // use date time including the updates from setup
        backfila.runBackfill<MakeMigratingPublishableEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestMigratingPublishableEntity::class.qualifiedName!!,
                updatedAt = now.toString(),
                shouldEmitEvents = false,
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val dbEntity = getDbEntity(session, entityToken)
            assertThat(dbEntity.version).isEqualTo(2001)
            assertThat(dbEntity.sourceVersion).isEqualTo(2000)
        }

        assertThat(eventBus.takeEvents<TestMigratingPublishableEntityEvent>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `dry run does nothing`() {
        backfila.runBackfill<MakeMigratingPublishableEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingPublishableEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestMigratingPublishableEntity::class.qualifiedName!!,
            ),
            dryRun = true,
        )

        transactor.callPrimary { session ->
            val dbEntity = getDbEntity(session, entityToken)
            assertThat(dbEntity.version).isEqualTo(1001)
            assertThat(dbEntity.sourceVersion).isEqualTo(2000)
        }

        assertThat(eventBus.takeEvents<TestMigratingPublishableEntityEvent>()).isEmpty()
    }

    private fun createEntity(
        session: WriteSession,
        name: String,
        active: Boolean = true,
        country: Country = Country.CAN,
        token: Token<TEST_TYPE> = Token.generate(),
    ): DbTestMigratingPublishableEntity {
        val entity = DbTestMigratingPublishableEntity()
        entity.namedEntity.name = name
        entity.active = active
        entity.country = country
        entity.token = token

        return session.save(entity)
    }

    private fun getDbEntity(
        session: WriteSession,
        entityToken: Token<TEST_TYPE>,
    ): DbTestMigratingPublishableEntity {
        // Use a query rather than session.getByToken() because that will return previously loaded value.
        return session.createYawnCriteria(DbTestMigratingPublishableEntityTable) { entity ->
            addEq(entity.token, entityToken)
        }.uniqueResult()!!
    }

    fun forceUpdateSourceVersion(
        session: WriteSession,
        entity: DbMigratingReplicatedEntity<*>,
        newSourceVersion: Long,
    ) {
        val tableName = entity::class.findAnnotation<Table>()!!.name

        // We know better, hibernate doesn't allow us to muck with versions directly.
        @Suppress("DoNotUseNativeQueries") // :^)
        session.hibernateSession().createNativeQuery(
            """
              UPDATE $tableName
              SET source_version = :newSourceVersion
              WHERE id = :id
            """.trimIndent(),
        )
            .setParameter("id", entity.id)
            .setParameter("newSourceVersion", newSourceVersion)
            .executeUpdate()
    }
}
