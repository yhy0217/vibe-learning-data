package com.faire.catalogs.admin_restock.service

import com.faire.catalogs.admin_restock.service.AdminRestockSlackMessageFormatter.RestockMessageInput
import com.faire.catalogs.admin_restock.service.AdminRestockSlackMessageFormatter.WaitingRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class AdminRestockSlackMessageFormatterTest {
    private val input = RestockMessageInput(
        brandName = "Acme",
        productName = "Candle",
        productOptionName = "Large",
        restockedCount = 12,
        waitingRetailers = listOf(
            WaitingRetailer(name = "Shop A", adminUrl = "https://admin.faire.com/retailers/r_1"),
            WaitingRetailer(name = "Shop B", adminUrl = "https://admin.faire.com/retailers/r_2"),
        ),
    )

    @Test
    fun `formats full message with retailer links`() {
        assertThat(AdminRestockSlackMessageFormatter.format(input)).isEqualTo(
            """
            :package: *Restocked:* Acme - Candle (Large)
            12 units back in stock.

            Retailers waiting for this item:
            - <https://admin.faire.com/retailers/r_1|Shop A>
            - <https://admin.faire.com/retailers/r_2|Shop B>
            """.trimIndent(),
        )
    }

    @Test
    fun `uses singular unit for a count of one`() {
        val message = AdminRestockSlackMessageFormatter.format(input.copy(restockedCount = 1))

        assertThat(message).contains("1 unit back in stock.")
    }

    @Test
    fun `says inventory is not tracked when there is no count`() {
        val message = AdminRestockSlackMessageFormatter.format(input.copy(restockedCount = null))

        assertThat(message).contains("Back in stock (inventory not tracked).")
    }

    @Test
    fun `escapes slack control characters in names`() {
        val message = AdminRestockSlackMessageFormatter.format(
            input.copy(
                brandName = "A&B <Co>",
                productName = "<!channel> Candle",
                productOptionName = "Red > Blue",
                waitingRetailers = listOf(WaitingRetailer(name = "<@U1> Shop", adminUrl = "https://x.com/r")),
            ),
        )

        assertThat(message).contains("A&amp;B &lt;Co&gt; - &lt;!channel&gt; Candle (Red &gt; Blue)")
        assertThat(message).contains("<https://x.com/r|&lt;@U1&gt; Shop>")
    }

    @Test
    fun `encodes characters in urls that would break the slack link`() {
        val message = AdminRestockSlackMessageFormatter.format(
            input.copy(waitingRetailers = listOf(WaitingRetailer(name = "Shop", adminUrl = "https://x.com/a|b>c"))),
        )

        assertThat(message).contains("<https://x.com/a%7Cb%3Ec|Shop>")
    }
}
