package com.faire.carts.ddp

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CartsDdpBrandEligibilityCheckerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var checker: CartsDdpBrandEligibilityChecker

    @Test
    fun `returns empty map for empty brand tokens`() {
        assertThat(checker.areBrandsWhitelistedForDdp(setOf())).isEmpty()
    }

    @Test
    fun `returns false for a brand with no replicated shipping preference`() {
        val brandToken = Token.generate<BRAND>()

        val result = checker.areBrandsWhitelistedForDdp(setOf(brandToken))

        assertThat(result).containsExactly(entry(brandToken, false))
    }

    @Test
    fun `returns true for a brand whose replicated preference is DDP whitelisted`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.updateBrandShippingPreference(brandToken = brandToken, ddpWhitelisted = true)

        val result = checker.areBrandsWhitelistedForDdp(setOf(brandToken))

        assertThat(result).containsExactly(entry(brandToken, true))
    }

    @Test
    fun `distinguishes DDP status per brand when checking multiple brands`() {
        val ddpBrandToken = Token.generate<BRAND>()
        val nonDdpBrandToken = Token.generate<BRAND>()
        testSetupHelper.updateBrandShippingPreference(brandToken = ddpBrandToken, ddpWhitelisted = true)
        testSetupHelper.updateBrandShippingPreference(brandToken = nonDdpBrandToken, ddpWhitelisted = false)

        val result = checker.areBrandsWhitelistedForDdp(setOf(ddpBrandToken, nonDdpBrandToken))

        assertThat(result).containsExactly(entry(ddpBrandToken, true), entry(nonDdpBrandToken, false))
    }
}
