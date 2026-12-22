package com.faire.catalogs.products

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.products.service.ProductBackInStockNotificationWorkHandler
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.Event
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.back_in_stock.ProductBackInStockNotification
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class ProductBackInStockNotificationWorkHandlerTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    private val publishedEvents = mutableListOf<Event>()
    private val eventPublisher = mockk<EventPublisher> {
        every { publish(any<Event>()) } answers { publishedEvents += firstArg<Event>() }
    }
    private val handler = ProductBackInStockNotificationWorkHandler(eventPublisher)

    @Test
    fun `publishes a product notification`() {
        handler.handle(
            ProductBackInStockNotification(
                productToken = productToken.id,
                productOptionToken = null,
                brandToken = brandToken.id,
            ),
        )

        assertThat(publishedEvents).containsExactly(
            BackInStockNotificationEvent(
                productToken = productToken,
                productOptionToken = null,
                brandToken = brandToken,
            ),
        )
    }

    @Test
    fun `publishes a product option notification`() {
        handler.handle(
            ProductBackInStockNotification(
                productToken = productToken.id,
                productOptionToken = productOptionToken.id,
                brandToken = brandToken.id,
            ),
        )

        assertThat(publishedEvents).containsExactly(
            BackInStockNotificationEvent(
                productToken = productToken,
                productOptionToken = productOptionToken,
                brandToken = brandToken,
            ),
        )
    }

    @Test
    fun `rejects a notification without a product token`() {
        assertThatThrownBy {
            handler.handle(
                ProductBackInStockNotification(
                    productToken = null,
                    productOptionToken = productOptionToken.id,
                    brandToken = brandToken.id,
                ),
            )
        }.isIllegalArgumentException("productToken")

        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `rejects a notification without a brand token`() {
        assertThatThrownBy {
            handler.handle(
                ProductBackInStockNotification(
                    productToken = productToken.id,
                    productOptionToken = null,
                    brandToken = null,
                ),
            )
        }.isIllegalArgumentException("brandToken")

        assertThat(publishedEvents).isEmpty()
    }
}
