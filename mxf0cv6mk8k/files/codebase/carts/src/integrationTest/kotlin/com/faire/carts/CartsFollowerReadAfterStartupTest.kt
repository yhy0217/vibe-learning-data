package com.faire.carts

import com.faire.carts.persistence.CartQueries
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsFollowerReadAfterStartupTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `follower reads of the carts schema succeed in the first test after startup`() {
        val retailerCurrency = transactor.callFollowerReadOnly { session ->
            CartQueries.getRetailerCurrency(session, Token.generate<CART>())
        }

        assertThat(retailerCurrency).isNull()
    }
}
