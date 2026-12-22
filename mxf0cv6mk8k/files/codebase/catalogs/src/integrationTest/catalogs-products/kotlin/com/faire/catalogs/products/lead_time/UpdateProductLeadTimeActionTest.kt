package com.faire.catalogs.products.lead_time

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isIllegalStateException
import com.faire.api.isSessionException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.catalogs.products.lead_time.endpoint.UpdateProductLeadTimeAction
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeRequest
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeResponse
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductLeadTimeConfig
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val LOWER_BOUND_LEAD_TIME_DAYS = 3L
private const val UPPER_BOUND_LEAD_TIME_DAYS = 7L

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class UpdateProductLeadTimeActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var updateProductLeadTimeAction: UpdateProductLeadTimeAction

    private lateinit var brandUser: BrandUserTester

    @Test
    fun `non-owner maker cannot update product lead time`() {
        brandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val product = buildProductWithActiveCustomization()

        val otherBrandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())

        assertThatThrownBy {
            otherBrandUser.action<UpdateProductLeadTimeAction>().updateProductLeadTime(
                productToken = product.token!!,
                request = UpdateProductLeadTimeRequest(
                    productToken = product.token,
                    leadTimeConfig = ProductLeadTimeConfig(
                        lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                        upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                    ),
                ),
            )
        }.isSessionException()
    }

    @Test
    fun `HTTP owner update returns empty response`() {
        brandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val product = buildProductWithActiveCustomization()

        val response = brandUser.action<UpdateProductLeadTimeAction>().updateProductLeadTime(
            productToken = product.token!!,
            request = UpdateProductLeadTimeRequest(
                productToken = product.token,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                    upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                ),
            ),
        )

        assertThat(response).isEqualTo(UpdateProductLeadTimeResponse())
    }

    @Test
    fun `HTTP without session is rejected`() {
        brandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val product = buildProductWithActiveCustomization()

        assertThatThrownBy {
            updateProductLeadTimeAction.updateProductLeadTime(
                productToken = product.token!!,
                request = UpdateProductLeadTimeRequest(
                    productToken = product.token,
                    leadTimeConfig = ProductLeadTimeConfig(
                        lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                        upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                    ),
                ),
            )
        }.isIllegalStateException("Attempted to get null session")
    }

    @Test
    fun `RPC without productToken is rejected`() {
        assertThatThrownBy {
            updateProductLeadTimeAction.UpdateProductLeadTime(
                request = UpdateProductLeadTimeRequest(
                    leadTimeConfig = ProductLeadTimeConfig(
                        lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                        upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                    ),
                ),
            )
        }.isBadRequest("productToken")
    }

    @Test
    fun `RPC without session succeeds for another brand product`() {
        brandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val product = buildProductWithActiveCustomization()
        val productToken = product.token!!.toToken<PRODUCT>()

        val response = updateProductLeadTimeAction.UpdateProductLeadTime(
            request = UpdateProductLeadTimeRequest(
                productToken = product.token,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                    upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                ),
            ),
        )

        assertThat(response).isEqualTo(UpdateProductLeadTimeResponse())
        transactor.callPrimaryReadOnly { session ->
            with(ProductLeadTimeQueries.findByProductToken(session, productToken)!!) {
                assertThat(lowerBoundLeadTimeDays).isEqualTo(LOWER_BOUND_LEAD_TIME_DAYS)
                assertThat(upperBoundLeadTimeDays).isEqualTo(UPPER_BOUND_LEAD_TIME_DAYS)
            }
        }
    }

    private fun buildProductWithActiveCustomization(): Product {
        val customization = ProductCustomization(
            fieldName = "Engraving",
            active = true,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        return productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brandUser.brand)
    }
}
