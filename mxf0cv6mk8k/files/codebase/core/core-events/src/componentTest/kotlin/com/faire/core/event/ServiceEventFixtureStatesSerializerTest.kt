package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.gson.GsonModule
import com.faire.core.gson.adapters.FaireGsonTypeAdapterModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

@TagProductArea(ProductArea.EVENTS)
internal class ServiceEventFixtureStatesSerializerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            ServiceEventFixtureModule,
            FaireGsonTypeAdapterModule(),
            TestEventsModule(),
            TestAudienceProfileDynamoModule,
            object : GsonModule() {
                override fun configureGson() {
                    addTypeAdapter<ServiceEventFixture.States>().toInstance(ServiceEventFixture.StatesDeserializer)
                }
            },
            object : KAbstractModule() {
                override fun configure() {
                    bind<SessionDataProvider>()
                        .toInstance(object : SessionDataProvider {
                            override fun get(): SessionData? = null
                            override fun getOrThrow(): Nothing = error("No session")
                        })
                }
            },
        )
        .build()

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `verify deserialziation of simple token key`() {
        val TOKEN by eventIdentifier<Token<BRAND>, BrandEvent>()

        val tokenEvent = BrandEvent("b_token".toToken())

        val states = ServiceEventFixture.States(
            data = ConcurrentHashMap(
                mapOf(TOKEN to ConcurrentHashMap(mapOf(tokenEvent.token to tokenEvent))),
            ),
        )

        val serialized = gson.toJsonTree(states)
        val deserialized = gson.fromJson<ServiceEventFixture.States>(serialized)
        assertThat(deserialized).isEqualTo(states)
    }

    @Test
    fun `verify serialization of pair key`() {
        val PAIR by eventIdentifier<Pair<Token<BRAND>, Token<RETAILER>>, OtherEvent>()

        val pairEvent = OtherEvent("b_pair".toToken())

        val states = ServiceEventFixture.States(
            data = ConcurrentHashMap(
                mapOf(
                    PAIR to ConcurrentHashMap(
                        mapOf((pairEvent.token to "r_pair".toToken<RETAILER>()) to pairEvent),
                    ),
                ),
            ),
        )

        val serialized = gson.toJsonTree(states)
        val deserialized = gson.fromJson<ServiceEventFixture.States>(serialized)
        assertThat(deserialized.data).isEqualTo(states.data)
    }

    @Test
    fun `verify serialization of empty state`() {
        val states = ServiceEventFixture.States(
            data = ConcurrentHashMap(),
        )

        val serialized = gson.toJsonTree(states)
        val deserialized = gson.fromJson<ServiceEventFixture.States>(serialized)
        assertThat(deserialized.data).isEqualTo(states.data)
    }

    private val TOKEN by eventIdentifier<Token<RETAILER>, OtherEvent>()

    @Test
    fun `verify EventIdentifier equality`() {
        val TOKEN by eventIdentifier<Token<BRAND>, BrandEvent>()
        val TOKEN2 by eventIdentifier<Token<BRAND>, BrandEvent>()

        // we abuse variable scoping to get two instances of EventIdentifier with the same name but different types
        assertThat(this.TOKEN).isEqualTo(TOKEN)
        // this assures that two instances with different names but the same types are not equal
        assertThat(TOKEN).isNotEqualTo(TOKEN2)
    }
}

private data class BrandEvent(
    val token: Token<BRAND>,
) : Event {
    override fun shardingKey(): String = token.id
}

private data class OtherEvent(
    val token: Token<BRAND>,
) : Event {
    override fun shardingKey(): String = token.id
}
