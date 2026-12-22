package com.faire.catalogs.products

import com.faire.api.isIllegalStateException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.products.service.BackInStockNotifier
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBackInStockNotifierTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var backInStockNotifier: BackInStockNotifier

    private val brandToken = "b_abcde".toToken<BRAND>()
    private val productToken1 = "p_abcde".toToken<PRODUCT>()
    private val productOptionToken1 = "po_abcde".toToken<PRODUCT_OPTION>()
    private val productOptionToken2 = "po_defgh".toToken<PRODUCT_OPTION>()

    private val productToken2 = "p_12345".toToken<PRODUCT>()

    @Test
    fun `notifyProduct publishes events on commit of a transaction`() {
        transactor.callPrimary { session ->
            backInStockNotifier.notifyProduct(session, brandToken, productToken1)
            backInStockNotifier.notifyProduct(session, brandToken, productToken2)

            assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()
        }

        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>())
            .containsExactlyInAnyOrder(
                BackInStockNotificationEvent(
                    productToken = productToken1,
                    productOptionToken = null,
                    brandToken = brandToken,
                ),
                BackInStockNotificationEvent(
                    productToken = productToken2,
                    productOptionToken = null,
                    brandToken = brandToken,
                ),
            )
    }

    @Test
    fun `notifyProduct does not emit events on rollback`() {
        assertThatThrownBy {
            transactor.callPrimary { session ->
                backInStockNotifier.notifyProduct(session, brandToken, productToken1)

                assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()

                error("expected")
            }
        }.isIllegalStateException()

        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()
    }

    @Test
    fun `notifyProductOption publishes events on commit of a transaction`() {
        transactor.callPrimary { session ->
            backInStockNotifier.notifyProductOption(session, brandToken, productToken1, productOptionToken1)
            backInStockNotifier.notifyProductOption(session, brandToken, productToken1, productOptionToken2)

            assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()
        }

        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>())
            .containsExactlyInAnyOrder(
                BackInStockNotificationEvent(
                    productToken = productToken1,
                    productOptionToken = productOptionToken1,
                    brandToken = brandToken,
                ),
                BackInStockNotificationEvent(
                    productToken = productToken1,
                    productOptionToken = productOptionToken2,
                    brandToken = brandToken,
                ),
            )
    }

    @Test
    fun `notifyProductOption does not emit events on rollback`() {
        assertThatThrownBy {
            transactor.callPrimary { session ->
                backInStockNotifier.notifyProductOption(session, brandToken, productToken1, productOptionToken1)

                assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()

                error("expected")
            }
        }.isIllegalStateException()

        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()
    }

    @Test
    fun `mixed notifications are all published`() {
        transactor.callPrimary { session ->
            backInStockNotifier.notifyProduct(session, brandToken, productToken1)
            backInStockNotifier.notifyProductOption(session, brandToken, productToken1, productOptionToken1)
            backInStockNotifier.notifyProductOption(session, brandToken, productToken2, productOptionToken2)

            assertThat(eventBus.takeEvents<BackInStockNotificationEvent>()).isEmpty()
        }

        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>())
            .containsExactlyInAnyOrder(
                BackInStockNotificationEvent(
                    productToken = productToken1,
                    productOptionToken = null,
                    brandToken = brandToken,
                ),
                BackInStockNotificationEvent(
                    productToken = productToken1,
                    productOptionToken = productOptionToken1,
                    brandToken = brandToken,
                ),
                BackInStockNotificationEvent(
                    productToken = productToken2,
                    productOptionToken = productOptionToken2,
                    brandToken = brandToken,
                ),
            )
    }
}
