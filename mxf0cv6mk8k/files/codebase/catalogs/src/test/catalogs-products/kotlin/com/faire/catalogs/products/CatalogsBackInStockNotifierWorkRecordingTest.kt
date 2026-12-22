package com.faire.catalogs.products

import com.faire.catalogs.post_transaction_work.FakePostTransactionWorkPublisher
import com.faire.catalogs.products.service.BackInStockNotificationWorkOrigin
import com.faire.catalogs.products.service.BackInStockNotificationWorkQueue
import com.faire.catalogs.products.service.CatalogsBackInStockNotifier
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.products.back_in_stock.ProductBackInStockNotification
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsBackInStockNotifierWorkRecordingTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val session = mockk<WriteSession>()

    private val workPublisher = FakePostTransactionWorkPublisher<ProductBackInStockNotification>(
        queueName = BackInStockNotificationWorkQueue.queueName,
    )

    private val notifier = CatalogsBackInStockNotifier(workPublisher)

    @Test
    fun `notifyProduct records post-transaction work keyed by the product`() {
        notifier.notifyProduct(session, brandToken, productToken)

        with(workPublisher.published.single()) {
            assertThat(subject).isEqualTo("${productToken.id}:")
            assertThat(origin).isEqualTo(BackInStockNotificationWorkOrigin.PRODUCT)
            assertThat(ProductBackInStockNotification.ADAPTER.decode(payload.toByteArray())).isEqualTo(
                ProductBackInStockNotification(
                    productToken = productToken.id,
                    productOptionToken = null,
                    brandToken = brandToken.id,
                ),
            )
        }
    }

    @Test
    fun `notifyProductOption records post-transaction work keyed by product and option`() {
        notifier.notifyProductOption(session, brandToken, productToken, productOptionToken)

        with(workPublisher.published.single()) {
            assertThat(subject).isEqualTo("${productToken.id}:${productOptionToken.id}")
            assertThat(origin).isEqualTo(BackInStockNotificationWorkOrigin.PRODUCT_OPTION)
            assertThat(ProductBackInStockNotification.ADAPTER.decode(payload.toByteArray())).isEqualTo(
                ProductBackInStockNotification(
                    productToken = productToken.id,
                    productOptionToken = productOptionToken.id,
                    brandToken = brandToken.id,
                ),
            )
        }
    }
}
