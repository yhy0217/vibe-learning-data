package com.faire.catalogs.products

import com.faire.api.isIllegalStateException
import com.faire.catalogs.TestDb
import com.faire.catalogs.post_transaction_work.KeyRecordingPostTransactionWorkPublisher
import com.faire.catalogs.post_transaction_work.PostTransactionWorkState
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStoreTester
import com.faire.catalogs.post_transaction_work.TestDbConnectionScope
import com.faire.catalogs.post_transaction_work.TestPostTransactionWorkPayloadValidation
import com.faire.catalogs.post_transaction_work.createPostTransactionWorkPublisher
import com.faire.catalogs.post_transaction_work.createPostTransactionWorkStore
import com.faire.catalogs.products.service.BackInStockNotificationWorkOrigin
import com.faire.catalogs.products.service.BackInStockNotificationWorkQueue
import com.faire.catalogs.products.service.CatalogsBackInStockNotifier
import com.faire.catalogs.products.service.ProductBackInStockNotificationWorkHandler
import com.faire.catalogs.products.settings.CatalogsProductsSetting
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.products.back_in_stock.ProductBackInStockNotification
import com.faire.settings.FakeSettings
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@TagProductArea(ProductArea.INVENTORY)
internal class BackInStockNotificationWorkPublisherTest {
    companion object {
        @JvmField
        @RegisterExtension
        val db = TestDb.create()
    }

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    private val settings = FakeSettings.create(definitions = setOf(CatalogsProductsSetting))
    private val store = createPostTransactionWorkStore()
    private val workPublisher = KeyRecordingPostTransactionWorkPublisher(
        createPostTransactionWorkPublisher(
            store = store,
            clock = TestClock(),
            config = BackInStockNotificationWorkQueue.toConfig(
                handler = mockk<ProductBackInStockNotificationWorkHandler>(),
                settings = settings,
            ),
            payloadValidation = TestPostTransactionWorkPayloadValidation.create(),
        ),
    )
    private val notifier = CatalogsBackInStockNotifier(workPublisher = workPublisher)
    private val tester = PostTransactionWorkStoreTester(
        store = store,
        connectionScope = TestDbConnectionScope(db),
    )

    @Test
    fun `a committed product notification leaves one pending row for the product`() {
        db.inTransaction { session -> notifier.notifyProduct(session, brandToken, productToken) }

        tester.assertWork(workPublisher.keys.single(), "Committed work should be pending") {
            hasQueueName(BackInStockNotificationWorkQueue.queueName)
            hasSubject("${productToken.id}:")
            hasOrigin(BackInStockNotificationWorkOrigin.PRODUCT)
            hasPayloadProto(
                ProductBackInStockNotification(
                    productToken = productToken.id,
                    productOptionToken = null,
                    brandToken = brandToken.id,
                ),
            )
            hasState(PostTransactionWorkState.PENDING)
        }
    }

    @Test
    fun `a committed option notification leaves one pending row for the option`() {
        db.inTransaction { session ->
            notifier.notifyProductOption(session, brandToken, productToken, productOptionToken)
        }

        tester.assertWork(workPublisher.keys.single(), "Committed work should be pending") {
            hasSubject("${productToken.id}:${productOptionToken.id}")
            hasOrigin(BackInStockNotificationWorkOrigin.PRODUCT_OPTION)
            hasPayloadProto(
                ProductBackInStockNotification(
                    productToken = productToken.id,
                    productOptionToken = productOptionToken.id,
                    brandToken = brandToken.id,
                ),
            )
            hasState(PostTransactionWorkState.PENDING)
        }
    }

    @Test
    fun `a rolled-back write leaves no row`() {
        assertThatThrownBy {
            db.inTransaction { session ->
                notifier.notifyProduct(session, brandToken, productToken)
                notifier.notifyProductOption(session, brandToken, productToken, productOptionToken)
                error("rollback")
            }
        }.isIllegalStateException()

        assertThat(workPublisher.keys).hasSize(2)
        assertThat(workPublisher.keys).allSatisfy { key -> assertThat(tester.get(key)).isNull() }
        assertThat(tester.backlog(BackInStockNotificationWorkQueue.queueName).due).isEqualTo(0L)
    }
}
