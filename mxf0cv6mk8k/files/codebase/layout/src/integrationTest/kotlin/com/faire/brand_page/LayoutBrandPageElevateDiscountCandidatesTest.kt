package com.faire.brand_page

import com.faire.api.NotFoundException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutBrandPageElevateDiscountCandidatesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var dataLoader: LayoutBrandPageFaireFundedPromoDataLoader

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `throws not found for a brand that is not replicated`() {
        val retailerToken = testSetupHelper.createRetailer().token

        assertThatThrownBy {
            dataLoader.loadFaireFundedPromoData(retailerToken, Token.generate<BRAND>(), clock.currentDateTime())
        }.isInstanceOf(NotFoundException::class.java)
    }
}
