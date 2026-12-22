package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBackInStockSubscriptionTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.applyIfNotNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.EVENTS)
internal class BackInStockSubscriptionEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    private val userToken = Token.generate<USER>()
    private val productOptionTokens = List(2) { Token.generate<PRODUCT_OPTION>() }

    @Test
    fun `ignores second event with the same status`() {
        var version = 0L
        // Publish twice to make sure we don't fail on the second insert
        repeat(2) {
            for (productOptionToken in productOptionTokens) {
                testSetupHelper.publishBackInStockNotificationEvent(
                    version = version++,
                    productOptionToken = productOptionToken,
                    userToken = userToken,
                )
            }
            clock.advance(1, TimeUnit.HOURS)
        }

        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens)
    }

    @Test
    fun `cannot have multiple subscriptions for same eventIdentifier for the same recipientIdentifier`() {
        for (productOptionToken in productOptionTokens) {
            testSetupHelper.publishBackInStockNotificationEvent(
                productOptionToken = productOptionToken,
                userToken = userToken,
            )
        }

        testSetupHelper.publishBackInStockNotificationEvent(
            version = 1,
            completedAt = clock.currentDateTime().plusDays(2),
            productOptionToken = productOptionTokens.first(),
            createdAt = clock.currentDateTime().plusDays(1),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(
            productOptionTokens.first(),
            active = false,
            sourceVersion = 1,
            createdAt = clock.currentDateTime().plusDays(1),
        )
        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens.last(), active = true)

        testSetupHelper.publishBackInStockNotificationEvent(
            version = 3,
            productOptionToken = productOptionTokens.first(),
            createdAt = clock.currentDateTime().plusDays(1),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens, active = true)
        assertEventSubscriptionsContainEventIdentifiers(listOf(), active = false)
    }

    @Test
    fun `does not create a new entry when the user deletes then undeletes the subscription`() {
        for (productOptionToken in productOptionTokens) {
            testSetupHelper.publishBackInStockNotificationEvent(
                productOptionToken = productOptionToken,
                userToken = userToken,
            )
        }

        testSetupHelper.publishBackInStockNotificationEvent(
            version = 1,
            deletedByRecipient = true,
            productOptionToken = productOptionTokens.first(),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(
            productOptionTokens.first(),
            active = false,
            sourceVersion = 1,
        )
        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens.last(), active = true)

        testSetupHelper.publishBackInStockNotificationEvent(
            version = 2,
            deletedByRecipient = false,
            productOptionToken = productOptionTokens.first(),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(listOf(), active = false)
        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens, active = true)
    }

    @Test
    fun `does not update entry when event is behind the current version or createdAt is lower`() {
        for (productOptionToken in productOptionTokens) {
            testSetupHelper.publishBackInStockNotificationEvent(
                productOptionToken = productOptionToken,
                userToken = userToken,
            )
        }

        testSetupHelper.publishBackInStockNotificationEvent(
            version = 2,
            deletedByRecipient = true,
            productOptionToken = productOptionTokens.first(),
            createdAt = clock.currentDateTime().minusDays(3),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(
            productOptionTokens.first(),
            active = true,
            sourceVersion = 0,
            createdAt = clock.currentDateTime(),
        )
        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens.last(), active = true)

        testSetupHelper.publishBackInStockNotificationEvent(
            version = 0,
            deletedByRecipient = true,
            productOptionToken = productOptionTokens.first(),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(
            productOptionTokens.first(),
            active = true,
            sourceVersion = 0,
            createdAt = clock.currentDateTime(),
        )
        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens.last(), active = true)
    }

    @Test
    fun `event is consumed when createdAt equal to existing entity created at but version is greater`() {
        for (productOptionToken in productOptionTokens) {
            testSetupHelper.publishBackInStockNotificationEvent(productOptionToken = productOptionToken, userToken = userToken)
        }
        testSetupHelper.publishBackInStockNotificationEvent(
            version = 2,
            deletedByRecipient = true,
            productOptionToken = productOptionTokens.first(),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(
            productOptionTokens.first(),
            active = false,
            sourceVersion = 2,
            createdAt = clock.currentDateTime(),
        )
        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens.last(), active = true)
    }

    @Test
    fun `event is consumed when createdAt greater than existing entity created at`() {
        for (productOptionToken in productOptionTokens) {
            testSetupHelper.publishBackInStockNotificationEvent(productOptionToken = productOptionToken, userToken = userToken)
        }

        testSetupHelper.publishBackInStockNotificationEvent(
            version = 1,
            deletedByRecipient = true,
            productOptionToken = productOptionTokens.first(),
            createdAt = clock.currentDateTime().plusDays(3),
            userToken = userToken,
        )

        assertEventSubscriptionsContainEventIdentifiers(
            productOptionTokens.first(),
            active = false,
            sourceVersion = 1,
            createdAt = clock.currentDateTime().plusDays(3),
        )
        assertEventSubscriptionsContainEventIdentifiers(productOptionTokens.last(), active = true)
    }

    private fun assertEventSubscriptionsContainEventIdentifiers(
        eventIdentifier: Token<PRODUCT_OPTION>,
        active: Boolean = true,
        createdAt: DateTime = clock.currentDateTime(),
        sourceVersion: Long = 0,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbEventSubscription = session.createYawnCriteria(DbBackInStockSubscriptionTable) { backInStockSubscriptions ->
                addEq(backInStockSubscriptions.cid.recipientIdentifier, userToken.id)
                addEq(backInStockSubscriptions.cid.eventIdentifier, eventIdentifier.id)
            }.uniqueResult()!!
            assertThat(dbEventSubscription.createdAt).isEqualTo(createdAt)
            assertThat(dbEventSubscription.sourceVersion).isEqualTo(sourceVersion)
            assertThat(dbEventSubscription.active).isEqualTo(active)
        }
    }

    private fun assertEventSubscriptionsContainEventIdentifiers(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
        active: Boolean? = null,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbEventSubscriptions = session.createYawnCriteria(DbBackInStockSubscriptionTable) { backInStockSubscriptions ->
                applyIfNotNull(active) { addEq(backInStockSubscriptions.active, it) }
                addEq(backInStockSubscriptions.cid.recipientIdentifier, userToken.id)
            }.list()
            assertThat(
                dbEventSubscriptions.map { it.cid.eventIdentifier },
            ).containsExactlyInAnyOrderElementsOf(productOptionTokens.map { it.id })
        }
    }
}
