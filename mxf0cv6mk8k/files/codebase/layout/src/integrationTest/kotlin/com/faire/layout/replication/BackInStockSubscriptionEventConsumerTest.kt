package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BackInStockSubscriptionQueries.getSubscriptions
import com.faire.persistence.Transactor
import com.faire.proto.data.EventSubscriptionType
import com.faire.retailers.EventSubscriptionEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BackInStockSubscriptionEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    private val userToken = Token.generate<USER>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `a new subscription is replicated as active`() {
        eventBus.simulatePublish(subscription(createdAt = clock.currentDateTime()))

        assertThat(activeStatus()).isEqualTo(mapOf(optionToken to true))
    }

    @Test
    fun `a completed or deleted subscription is replicated as inactive`() {
        val createdAt = clock.currentDateTime()
        eventBus.simulatePublish(subscription(createdAt = createdAt))
        assertThat(activeStatus()).isEqualTo(mapOf(optionToken to true))

        eventBus.simulatePublish(subscription(createdAt = createdAt, version = 2, deletedByRecipient = true))

        assertThat(activeStatus()).isEqualTo(mapOf(optionToken to false))
    }

    @Test
    fun `the most recently created subscription wins over a higher version of an older one`() {
        val resubscribedAt = clock.currentDateTime()
        eventBus.simulatePublish(subscription(createdAt = resubscribedAt))
        eventBus.simulatePublish(
            subscription(createdAt = resubscribedAt.minusDays(1), version = 5, deletedByRecipient = true),
        )

        assertThat(activeStatus()).isEqualTo(mapOf(optionToken to true))
    }

    private fun activeStatus(): Map<Token<PRODUCT_OPTION>, Boolean> {
        return transactor.callReplicaReadOnly { session ->
            getSubscriptions(session, userToken.id, listOf(optionToken.id))
                .associate { it.cid.eventIdentifier.toToken<PRODUCT_OPTION>() to it.active }
        }
    }

    private fun subscription(
        createdAt: DateTime,
        version: Long = 1,
        deletedByRecipient: Boolean = false,
    ): EventSubscriptionEvent {
        return EventSubscriptionEvent(
            version = version,
            eventType = EventSubscriptionType.BACK_IN_STOCK,
            eventIdentifier = optionToken.id,
            recipientIdentifier = userToken.id,
            completedAt = null,
            deletedByRecipient = deletedByRecipient,
            createdAt = createdAt,
        )
    }
}
