package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_USER_NOTIFICATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.BackInStockBrazeProductUrl.withOptionalNotificationToken
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAZE)
internal class BackInStockBrazeProductUrlTest {
    @Test
    fun `appends notificationToken when present`() {
        val productUrl = "https://www.faire.com/product/p_abc".toHttpUrl()
        val notificationToken = Token.generate<RETAILER_USER_NOTIFICATION>()

        val result = withOptionalNotificationToken(productUrl, notificationToken)

        with(result) {
            assertThat(queryParameter("notificationToken")).isEqualTo(notificationToken.id)
            assertThat(encodedPath).isEqualTo("/product/p_abc")
        }
    }

    @Test
    fun `does not add notificationToken when token is null`() {
        val productUrl = "https://www.faire.com/product/p_abc?productOptionToken=po_1".toHttpUrl()

        val result = withOptionalNotificationToken(productUrl, null)

        assertThat(result).isEqualTo(productUrl)
        assertThat(result.queryParameter("notificationToken")).isNull()
    }

    @Test
    fun `preserves existing query parameters when appending the token`() {
        val productUrl = "https://www.faire.com/product/p_abc?productOptionToken=po_1".toHttpUrl()
        val notificationToken = Token.generate<RETAILER_USER_NOTIFICATION>()

        val result = withOptionalNotificationToken(productUrl, notificationToken)

        with(result) {
            assertThat(queryParameter("productOptionToken")).isEqualTo("po_1")
            assertThat(queryParameter("notificationToken")).isEqualTo(notificationToken.id)
        }
    }
}
