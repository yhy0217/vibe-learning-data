package com.faire.core.event

import app.cash.backfila.embedded.Backfila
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

private const val SOURCE_VERSION = 2000L
private const val INITIAL_VERSION = 1001L

@TagProductArea(ProductArea.EVENTS)
internal class MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfillTest {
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
                    binder().bindDbEntity<DbTestTokenKeyedMigratingEntity>()
                    binder().bindDbEntity<DbTestImage>()
                    install(PublishableEntityModule<DbTestTokenKeyedMigratingEntity>())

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
            val entity = DbTestTokenKeyedMigratingEntity()
            entity.token = Token.generate()
            session.save(entity).token
        }

        transactor.callPrimary { session ->
            val entity = getEntity(session, entityToken)
            MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfill.forceUpdateVersion(session, entity, INITIAL_VERSION)
            forceUpdateSourceVersion(session, entity, SOURCE_VERSION)
        }

        eventBus.clearAllEvents()
    }

    @Test
    @RunJobs
    fun `wet run sets version gt source version`() {
        backfila.runBackfill<MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestTokenKeyedMigratingEntity::class.qualifiedName!!,
                shouldEmitEvents = true,
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val entity = getEntity(session, entityToken)
            assertThat(entity.version).isEqualTo(SOURCE_VERSION + 1)
            assertThat(entity.sourceVersion).isEqualTo(SOURCE_VERSION)
        }

        assertThat(eventBus.takeEvents<TestTokenKeyedMigratingEntityEvent>()).singleElement()
            .satisfies { event ->
                assertThat(event.token).isEqualTo(entityToken)
                assertThat(event.version).isEqualTo(SOURCE_VERSION + 1)
            }
    }

    @Test
    @RunJobs
    fun `wet run sets version gt source version if updated at gt requested`() {
        val now = clock.currentDateTime()

        backfila.runBackfill<MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestTokenKeyedMigratingEntity::class.qualifiedName!!,
                updatedAt = clock.currentDateTime().plusHours(1).toString(),
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val entity = getEntity(session, entityToken)
            assertThat(entity.version).isEqualTo(INITIAL_VERSION)
            assertThat(entity.sourceVersion).isEqualTo(SOURCE_VERSION)
        }

        backfila.runBackfill<MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestTokenKeyedMigratingEntity::class.qualifiedName!!,
                updatedAt = now.toString(),
                shouldEmitEvents = true,
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val entity = getEntity(session, entityToken)
            assertThat(entity.version).isEqualTo(SOURCE_VERSION + 1)
            assertThat(entity.sourceVersion).isEqualTo(SOURCE_VERSION)
        }

        assertThat(eventBus.takeEvents<TestTokenKeyedMigratingEntityEvent>()).singleElement()
            .satisfies { event ->
                assertThat(event.token).isEqualTo(entityToken)
                assertThat(event.version).isEqualTo(SOURCE_VERSION + 1)
            }
    }

    @Test
    @RunJobs
    fun `no events emitted if param is false`() {
        val now = clock.currentDateTime()

        backfila.runBackfill<MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestTokenKeyedMigratingEntity::class.qualifiedName!!,
                updatedAt = now.toString(),
                shouldEmitEvents = false,
            ),
            dryRun = false,
        )

        transactor.callPrimary { session ->
            val entity = getEntity(session, entityToken)
            assertThat(entity.version).isEqualTo(SOURCE_VERSION + 1)
            assertThat(entity.sourceVersion).isEqualTo(SOURCE_VERSION)
        }

        assertThat(eventBus.takeEvents<TestTokenKeyedMigratingEntityEvent>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `dry run does nothing`() {
        backfila.runBackfill<MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfill, _>(
            params = MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfillParameters(
                entityClass = DbTestTokenKeyedMigratingEntity::class.qualifiedName!!,
            ),
            dryRun = true,
        )

        transactor.callPrimary { session ->
            val entity = getEntity(session, entityToken)
            assertThat(entity.version).isEqualTo(INITIAL_VERSION)
            assertThat(entity.sourceVersion).isEqualTo(SOURCE_VERSION)
        }

        assertThat(eventBus.takeEvents<TestTokenKeyedMigratingEntityEvent>()).isEmpty()
    }

    private fun getEntity(
        session: WriteSession,
        token: Token<TEST_TYPE>,
    ): DbTestTokenKeyedMigratingEntity {
        return session.createYawnCriteria(DbTestTokenKeyedMigratingEntityTable) { entity ->
            addEq(entity.token, token)
        }.uniqueResult()!!
    }

    private fun forceUpdateSourceVersion(
        session: WriteSession,
        entity: DbMigratingReplicatedEntity<*>,
        newSourceVersion: Long,
    ) {
        val tableName = entity::class.findAnnotation<Table>()!!.name

        @Suppress("DoNotUseNativeQueries")
        session.hibernateSession().createNativeQuery(
            """
            UPDATE $tableName
            SET source_version = :newSourceVersion
            WHERE token = :token
            """.trimIndent(),
        )
            .setParameter("token", (entity as DbTestTokenKeyedMigratingEntity).token.id)
            .setParameter("newSourceVersion", newSourceVersion)
            .executeUpdate()
    }
}
