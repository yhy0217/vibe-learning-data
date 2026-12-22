package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkProductPriceIncreaseChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.PricingSetting
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.UserMilestone.BrandMilestone.BULK_UPLOADER_PRICE_INCREASED
import com.faire.retrofit.FakeCall
import com.faire.settings.Settings
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.SetBrandMilestoneResponse
import io.mockk.every
import io.mockk.mockk
import org.apache.http.HttpStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow

@TagProductArea(ProductArea.BRAND_PRICING)
internal class BulkProductPriceIncreaseCheckerTest {

    private val settings: Settings = mockk(relaxed = true)
    private val internalMilestoneServiceApi: InternalMilestoneServiceApi = mockk(relaxed = true)

    private val checker = BulkProductPriceIncreaseChecker(
        settings = settings,
        internalMilestoneServiceApi = internalMilestoneServiceApi,
    )

    @Test
    fun `checkAndRecordPriceIncrease handles OptimisticLockException gracefully`() {
        val brandToken = Token.generate<BRAND>()

        // Original price $10, modified price $50 (400% increase)
        val originalProduct = createProductWithPrice(1000)
        val modifiedProduct = createProductWithPrice(5000)

        // 10% threshold for price increase
        every {
            settings.get(PricingSetting.PRICING_PARITY_WHOLESALE_PRICE_CHANGE_REMINDER_LIMIT_BPS)
        } returns 1000L

        var setBrandMilestoneWasCalled = false
        every {
            internalMilestoneServiceApi.setBrandMilestones(
                match { request -> request.brandMilestones.single().brandMilestone == BULK_UPLOADER_PRICE_INCREASED },
            )
        } answers {
            setBrandMilestoneWasCalled = true
            FakeCall.mockError<SetBrandMilestoneResponse>(code = HttpStatus.SC_CONFLICT) {
                "Concurrent update by another worker"
            }
        }

        assertDoesNotThrow {
            checker.checkAndRecordPriceIncrease(brandToken, originalProduct, modifiedProduct)
        }

        assertThat(setBrandMilestoneWasCalled)
            .withFailMessage("Modified product did not breach threshold")
            .isTrue()
    }

    private fun createProductWithPrice(
        amountCents: Long,
    ): Product {
        return Product(
            token = "p_test123",
            brandToken = "b_test123",
            options = listOf(
                ProductOption(
                    token = "po_test123",
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = amountCents, currency = "USD"),
                        ),
                    ),
                ),
            ),
        )
    }
}
