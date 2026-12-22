package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandLinkSetupStage.COMPLETED
import com.faire.shop_integration.BrandLinkSetupStage.FAILED
import com.faire.shop_integration.BrandLinkSetupStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSetupStage.PULLING_FROM_FAIRE
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandLinkSetupFailureGuardTest {

    @ParameterizedTest
    @MethodSource("cases")
    fun `should only mark FAILED when the link is not already LINKED or COMPLETED`(testCase: TestCase) {
        assertThat(
            BrandLinkSetupFailureGuard.canMarkSetupFailed(
                linkState = testCase.linkState,
                setupStage = testCase.setupStage,
            ),
        ).isEqualTo(testCase.expected)
    }

    data class TestCase(
        val linkState: BrandLinkState,
        val setupStage: BrandLinkSetupStage,
        val expected: Boolean,
    )

    companion object {
        @JvmStatic
        fun cases(): List<TestCase> {
            return listOf(
                TestCase(BrandLinkState.LINKING, NOT_STARTED, true),
                TestCase(BrandLinkState.LINKING, PULLING_FROM_FAIRE, true),
                TestCase(BrandLinkState.LINKING, FAILED, true),
                TestCase(BrandLinkState.LINKING, COMPLETED, false),
                TestCase(BrandLinkState.LINKED, NOT_STARTED, false),
                TestCase(BrandLinkState.LINKED, COMPLETED, false),
            )
        }
    }
}
