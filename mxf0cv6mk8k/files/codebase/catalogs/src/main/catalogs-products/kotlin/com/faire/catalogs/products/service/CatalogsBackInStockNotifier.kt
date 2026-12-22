package com.faire.catalogs.products.service

import com.faire.catalogs.post_transaction_work.PostTransactionWorkPublisher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.products.back_in_stock.ProductBackInStockNotification
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Records each back-in-stock notification inside the write that put the product or option back on sale, so it is
 * published if and only if that write commits. Each notification is recorded as post-transaction work keyed by product
 * and option.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsBackInStockNotifier @Inject constructor(
    private val workPublisher: PostTransactionWorkPublisher<ProductBackInStockNotification>,
) : BackInStockNotifier {

    override fun notifyProduct(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ) {
        notify(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = null,
        )
    }

    override fun notifyProductOption(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ) {
        notify(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
        )
    }

    private fun notify(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
    ) {
        workPublisher.publishEntityWork(
            session = session,
            subject = "${productToken.id}:${productOptionToken?.id.orEmpty()}",
            payload = ProductBackInStockNotification(
                productToken = productToken.id,
                productOptionToken = productOptionToken?.id,
                brandToken = brandToken.id,
            ),
            origin = if (productOptionToken == null) {
                BackInStockNotificationWorkOrigin.PRODUCT
            } else {
                BackInStockNotificationWorkOrigin.PRODUCT_OPTION
            },
        )
    }
}
