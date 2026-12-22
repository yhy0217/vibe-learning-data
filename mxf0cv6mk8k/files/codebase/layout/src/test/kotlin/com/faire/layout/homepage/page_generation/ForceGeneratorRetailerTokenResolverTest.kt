package com.faire.layout.homepage.page_generation

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class ForceGeneratorRetailerTokenResolverTest {
    @Test
    fun `returns empty set when retailerTokens is not provided`() {
        val result = ForceGeneratorRetailerTokenResolver.resolve(HomepageForceGeneratorParameters())

        assertThat(result).isEmpty()
    }

    @Test
    fun `parses a single retailer token`() {
        val retailerToken = "r_test123".toToken<RETAILER>()

        val result = ForceGeneratorRetailerTokenResolver.resolve(
            HomepageForceGeneratorParameters(retailerTokens = retailerToken.id),
        )

        assertThat(result).containsExactly(retailerToken)
    }

    @Test
    fun `parses and trims a comma-separated list of retailer tokens`() {
        val retailerToken1 = "r_test123".toToken<RETAILER>()
        val retailerToken2 = "r_test456".toToken<RETAILER>()

        val result = ForceGeneratorRetailerTokenResolver.resolve(
            HomepageForceGeneratorParameters(retailerTokens = " ${retailerToken1.id} , ${retailerToken2.id} "),
        )

        assertThat(result).containsExactlyInAnyOrder(retailerToken1, retailerToken2)
    }

    @Test
    fun `throws when retailerTokens is blank`() {
        assertThatThrownBy {
            ForceGeneratorRetailerTokenResolver.resolve(HomepageForceGeneratorParameters(retailerTokens = " "))
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `throws when retailerTokens contains an invalid token`() {
        assertThatThrownBy {
            ForceGeneratorRetailerTokenResolver.resolve(
                HomepageForceGeneratorParameters(retailerTokens = "not-a-valid-token"),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
