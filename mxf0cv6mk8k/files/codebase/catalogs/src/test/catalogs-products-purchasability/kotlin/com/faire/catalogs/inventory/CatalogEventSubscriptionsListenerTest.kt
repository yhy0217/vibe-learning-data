package com.faire.catalogs.inventory

import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscription
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import com.faire.proto.data.EventSubscriptionType
import com.faire.retailers.EventSubscriptionEvent
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostUpdateEvent
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val SUBSCRIPTION_CREATED_AT = DateTime(2024, 1, 1, 0, 0)

@TagProductArea(ProductArea.INVENTORY)
internal class CatalogEventSubscriptionsListenerTest {
    private val jobPublisher = NoopJobPublisher()
    private val listener = CatalogEventSubscriptionsListener(Provider { jobPublisher })

    @Test
    fun `onPostInsert publishes calculate job for a back-in-stock subscription on a product option`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val subscription = DbCatalogEventSubscription().apply {
            sync(backInStockEventFor(watchedToken = productOptionToken))
        }

        listener.onPostInsert(mockk<PostInsertEvent> { every { entity } returns subscription })

        assertThat(jobPublisher.takePublishedJobs<CalculateBackInStockCatalogEventSubscriptionsJob>())
            .containsExactly(CalculateBackInStockCatalogEventSubscriptionsJob(productOptionToken = productOptionToken))
    }

    @Test
    fun `onPostInsert publishes nothing when the watched token is a product rather than a product option`() {
        val subscription = DbCatalogEventSubscription().apply {
            sync(backInStockEventFor(watchedToken = Token.generate<PRODUCT>()))
        }

        listener.onPostInsert(mockk<PostInsertEvent> { every { entity } returns subscription })

        assertThat(jobPublisher.jobsPublished).isEmpty()
    }

    @Test
    fun `onPostUpdate publishes calculate job for a back-in-stock subscription on a product option`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val subscription = DbCatalogEventSubscription().apply {
            sync(backInStockEventFor(watchedToken = productOptionToken))
        }

        listener.onPostUpdate(mockk<PostUpdateEvent> { every { entity } returns subscription })

        assertThat(jobPublisher.takePublishedJobs<CalculateBackInStockCatalogEventSubscriptionsJob>())
            .containsExactly(CalculateBackInStockCatalogEventSubscriptionsJob(productOptionToken = productOptionToken))
    }

    @Test
    fun `onPostUpdate publishes nothing when the watched token is a product rather than a product option`() {
        val subscription = DbCatalogEventSubscription().apply {
            sync(backInStockEventFor(watchedToken = Token.generate<PRODUCT>()))
        }

        listener.onPostUpdate(mockk<PostUpdateEvent> { every { entity } returns subscription })

        assertThat(jobPublisher.jobsPublished).isEmpty()
    }

    private fun backInStockEventFor(watchedToken: Token<*>): EventSubscriptionEvent = EventSubscriptionEvent(
        version = 1,
        eventType = EventSubscriptionType.BACK_IN_STOCK,
        eventIdentifier = watchedToken.id,
        recipientIdentifier = Token.generate<USER>().id,
        completedAt = null,
        deletedByRecipient = false,
        createdAt = SUBSCRIPTION_CREATED_AT,
    )
}
