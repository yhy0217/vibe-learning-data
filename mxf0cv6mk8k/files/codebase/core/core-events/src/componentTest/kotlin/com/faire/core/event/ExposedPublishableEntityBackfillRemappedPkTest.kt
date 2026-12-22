package com.faire.core.event

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val REMAPPED_TOKEN_COLUMN = "brand_token"
private const val CHECKED_OUT_AT = "2026-01-01T00:00:00Z"

@TagProductArea(ProductArea.EVENTS)
@DisableInjectorCache
internal class ExposedPublishableEntityBackfillRemappedPkTest {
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
                    binder().bindDbEntity<DbTestPublishableEntityWithRemappedToken>()
                    install(PublishableEntityModule<DbTestPublishableEntityWithRemappedToken>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()

                    bindSet<EventFilter> { }
                }
            },
        )
        .build()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs
    fun `publishes events when token SQL column override is set`() {
        createEntity(name = "foo")

        runBackfill(primaryKeyColumnOverride = REMAPPED_TOKEN_COLUMN)

        val entityEvent = eventBus.takeEvents<TestPublishableEntityEvent>().single()
        assertThat(entityEvent.name).isEqualTo("foo")
    }

    @Test
    @RunJobs
    fun `cart filter publishes only prepack items with positive quantity and no checkout`() {
        assertCartFilterMatches("productCollectionToken IS NOT NULL AND checkedOutAt IS NULL AND quantity > 0")
    }

    @Test
    @RunJobs
    fun `cart filter accepts lowercase and extra spacing in NULL operators`() {
        assertCartFilterMatches("productCollectionToken is not null AND checkedOutAt IS  NULL AND quantity > 0")
    }

    @Test
    fun `throws if primaryKeyColumnOverride is not a SQL column identifier`() {
        assertThatThrownBy {
            runBackfill(primaryKeyColumnOverride = "brand_token; DROP TABLE test_publishable_entity_remapped_pk")
        }.isBadRequest("primaryKeyColumnOverride must be a SQL column identifier")
    }

    private fun assertCartFilterMatches(sqlFilter: String) {
        val collectionToken = Token.generate<TEST_TYPE>()
        createEntity(name = "match", productCollectionToken = collectionToken)
        createEntity(name = "no-prepack")
        createEntity(
            name = "checked-out",
            productCollectionToken = collectionToken,
            checkedOutAt = DateTime.parse(CHECKED_OUT_AT),
        )
        createEntity(name = "zero-quantity", productCollectionToken = collectionToken, quantity = 0)

        runBackfill(primaryKeyColumnOverride = REMAPPED_TOKEN_COLUMN, sqlFilter = sqlFilter)

        assertThat(eventBus.takeEvents<TestPublishableEntityEvent>())
            .extracting<String> { it.name }
            .containsExactly("match")
    }

    private fun createEntity(
        name: String,
        token: Token<TEST_TYPE> = Token.generate(),
        productCollectionToken: Token<TEST_TYPE>? = null,
        checkedOutAt: DateTime? = null,
        quantity: Long = 1,
    ) {
        transactor.callPrimary { session ->
            val entity = DbTestPublishableEntityWithRemappedToken()
            entity.namedEntity.name = name
            entity.active = true
            entity.country = Country.CAN
            entity.token = token
            entity.productCollectionToken = productCollectionToken
            entity.checkedOutAt = checkedOutAt
            entity.quantity = quantity
            session.save(entity)
        }

        eventBus.clearEvents<TestPublishableEntityEvent>()
    }

    private fun runBackfill(primaryKeyColumnOverride: String?, sqlFilter: String? = null) {
        val run = backfila.createWetRun<ExposedPublishableEntityBackfill>(
            parameters = ExposedPublishableEntityBackfillParameters(
                entityClass = DbTestPublishableEntityWithRemappedToken::class.qualifiedName!!,
                targetServiceName = ALL_SERVICES_UNSAFE,
                primaryKeyColumnOverride = primaryKeyColumnOverride,
                sqlFilter = sqlFilter,
            ),
        )
        run.batchSize = 100
        run.execute()
    }
}
