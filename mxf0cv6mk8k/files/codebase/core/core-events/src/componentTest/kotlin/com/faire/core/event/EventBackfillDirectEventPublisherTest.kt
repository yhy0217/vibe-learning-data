package com.faire.core.event

import com.faire.address.Country
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

private val TARGET_SERVICE = ServiceName("inference")
private const val EXCLUDED_CONSUMER = "com.faire.test.TestScyllaConsumer"

@TagProductArea(ProductArea.EVENTS)
internal class EventBackfillDirectEventPublisherTest {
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
                    binder().bindDbEntity<DbTestPublishableEntity>()
                    install(PublishableEntityModule<DbTestPublishableEntity>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()

                    bindSet<EventFilter> { }
                }
            },
        )
        .build()

    @Inject
    private lateinit var directEventPublisher: EventBackfillDirectEventPublisher

    @Inject
    private lateinit var eventBackfillClient: FakeEventBackfillClient

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `sends the excluded consumer names to the target service`() {
        publishBatch(excludedConsumerNames = setOf(EXCLUDED_CONSUMER))

        val request = eventBackfillClient.requests.single()
        assertThat(request.eventStreamName).isEqualTo("test-publishable-entities")
        assertThat(request.excludedConsumerNames).containsExactly(EXCLUDED_CONSUMER)
        assertThat(request.events.single()).contains(""""name":"foo"""")
    }

    @Test
    fun `sends no excluded consumer names by default`() {
        publishBatch(excludedConsumerNames = setOf())

        assertThat(eventBackfillClient.requests.single().excludedConsumerNames).isEmpty()
    }

    @Test
    fun `fails when the target service ignores the excluded consumer names`() {
        eventBackfillClient.ignoresExcludedConsumerNames = true

        assertThatThrownBy { publishBatch(excludedConsumerNames = setOf(EXCLUDED_CONSUMER)) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("inference did not apply excludedConsumerNames [$EXCLUDED_CONSUMER]")
    }

    @Test
    fun `does not require confirmation when nothing is excluded`() {
        eventBackfillClient.ignoresExcludedConsumerNames = true

        publishBatch(excludedConsumerNames = setOf())

        assertThat(eventBackfillClient.requests).hasSize(1)
    }

    private fun publishBatch(excludedConsumerNames: Set<String>) {
        val event = TestPublishableEntityEvent(
            name = "foo",
            active = true,
            country = Country.CAN,
            token = "ttt_123".toToken<TEST_TYPE>(),
        )
        directEventPublisher.publishBatch(TARGET_SERVICE, listOf(event), clock.currentDateTime(), excludedConsumerNames)
    }
}
