package com.faire.catalogs.pricing_parity.mispricing

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.pricing_parity.mispricing.service.CatalogsPricingViolationProductDelistCriteriaChecker
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.createProductOptionPriceViolation
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.pricing_parity.ViolationState
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsPricingViolationProductDelistCriteriaCheckerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var criteriaChecker: CatalogsPricingViolationProductDelistCriteriaChecker

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productOption: ProductOption

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        product = productBuilderProvider.get().build(brand)
        productOption = product.options.single()
    }

    @Test
    fun `return true if the product is delisted`() {
        serviceEventFixture.createProductOptionPriceViolation(
            productToken = product.token!!.toToken(),
            productOptionToken = productOption.token!!.toToken(),
            violationState = ViolationState.DELISTED,
        )
        assertCheckerResult(true)
    }

    @Test
    fun `return true if the product is not for sale and is in review`() {
        serviceEventFixture.createProductOptionPriceViolation(
            productToken = product.token!!.toToken(),
            productOptionToken = productOption.token!!.toToken(),
            violationState = ViolationState.IN_REVIEW,
        )
        val brandUser = brandUserTesterFactory.signUp(brand)
        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            ),
        )

        assertCheckerResult(true)
    }

    @Test
    fun `return false if there is no violations`() {
        assertCheckerResult(false)
    }

    private fun assertCheckerResult(delisted: Boolean) {
        val shouldBeDelisted = transactor.callPrimaryReadOnly { session ->
            criteriaChecker.shouldBeDelisted(session, product.token!!.toToken())
        }
        assertThat(shouldBeDelisted).isEqualTo(delisted)
    }
}
