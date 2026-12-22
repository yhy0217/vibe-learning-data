package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscriptionTable
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.createEventSubscription
import com.faire.retailers.updateEventSubscription
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_NOTIFICATIONS)
internal class CatalogBackInStockSubscriptionEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `upserting back in stock subscriptions works correctly`() {
        val eventSubscription = serviceEventFixture.createEventSubscription()
        // test that creating an event creates an entity in the db
        transactor.callPrimaryReadOnly { session ->
            val subscription = session.createYawnCriteria(DbCatalogEventSubscriptionTable) { subscription ->
                addEq(subscription.eventType, eventSubscription.eventType)
                addEq(subscription.watchedToken, eventSubscription.eventIdentifier.toToken<PRODUCT>())
                addEq(subscription.recipientIdentifier, eventSubscription.recipientIdentifier.toToken<USER>())
            }.uniqueResult()

            assertThat(subscription).isNotNull()
        }

        val updatedEventSubscription = serviceEventFixture.updateEventSubscription(
            eventIdentifier = eventSubscription.eventIdentifier.toToken<PRODUCT>(),
            recipientIdentifier = eventSubscription.recipientIdentifier.toToken<USER>(),
        ) { it }

        transactor.callPrimaryReadOnly { session ->
            val subscription = session.createYawnCriteria(DbCatalogEventSubscriptionTable) { subscription ->
                addEq(subscription.eventType, updatedEventSubscription.eventType)
                addEq(subscription.watchedToken, updatedEventSubscription.eventIdentifier.toToken<PRODUCT>())
                addEq(subscription.recipientIdentifier, updatedEventSubscription.recipientIdentifier.toToken<USER>())
            }.uniqueResult()

            assertThat(subscription).isNotNull()
            assertThat(subscription?.sourceVersion).isEqualTo(updatedEventSubscription.version)
                .isGreaterThan(eventSubscription.version)
        }
    }

    @Test
    fun `adding a new subscription with an existing completed subscription works`() {
        val eventSubscription = serviceEventFixture.createEventSubscription()

        serviceEventFixture.updateEventSubscription(
            eventIdentifier = eventSubscription.eventIdentifier.toToken<PRODUCT>(),
            recipientIdentifier = eventSubscription.recipientIdentifier.toToken<USER>(),
        ) {
            it.copy(completedAt = clock.currentDateTime())
        }

        serviceEventFixture.createEventSubscription(
            eventIdentifier = eventSubscription.eventIdentifier.toToken<PRODUCT>(),
            recipientIdentifier = eventSubscription.recipientIdentifier.toToken<USER>(),
        )

        transactor.callPrimaryReadOnly { session ->
            val subscriptions = session.createYawnCriteria(DbCatalogEventSubscriptionTable) { subscription ->
                addEq(subscription.eventType, eventSubscription.eventType)
                addEq(subscription.watchedToken, eventSubscription.eventIdentifier.toToken<PRODUCT>())
                addEq(subscription.recipientIdentifier, eventSubscription.recipientIdentifier.toToken<USER>())
            }.list()

            assertThat(subscriptions).hasSize(2)
            assertThat(subscriptions).satisfiesExactlyInAnyOrder(
                { subscription -> assertThat(subscription.completedAt).isNotNull() },
                { subscription ->
                    assertThat(subscription.completedAt).isNull()
                    assertThat(subscription.deletedByRecipient).isFalse()
                },
            )
        }
    }

    @Test
    fun `adding a new subscription with an existing deleted subscription works`() {
        val eventSubscription = serviceEventFixture.createEventSubscription()

        serviceEventFixture.updateEventSubscription(
            eventIdentifier = eventSubscription.eventIdentifier.toToken<PRODUCT>(),
            recipientIdentifier = eventSubscription.recipientIdentifier.toToken<USER>(),
        ) {
            it.copy(deletedByRecipient = true)
        }
        serviceEventFixture.createEventSubscription(
            eventIdentifier = eventSubscription.eventIdentifier.toToken<PRODUCT>(),
            recipientIdentifier = eventSubscription.recipientIdentifier.toToken<USER>(),
        )

        transactor.callPrimaryReadOnly { session ->
            val subscriptions = session.createYawnCriteria(DbCatalogEventSubscriptionTable) { subscription ->
                addEq(subscription.eventType, eventSubscription.eventType)
                addEq(subscription.watchedToken, eventSubscription.eventIdentifier.toToken<PRODUCT>())
                addEq(subscription.recipientIdentifier, eventSubscription.recipientIdentifier.toToken<USER>())
            }.list()

            assertThat(subscriptions).hasSize(2)
            assertThat(subscriptions).satisfiesExactlyInAnyOrder(
                { subscription ->
                    assertThat(subscription.deletedByRecipient).isTrue()
                },
                { subscription ->
                    assertThat(subscription.completedAt).isNull()
                    assertThat(subscription.deletedByRecipient).isFalse()
                },
            )
        }
    }
}
