package com.faire.catalogs.products.sale_state.delisting

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.sale_state.delisting.service.CatalogsAdminDelistedProductDelistCriteriaChecker
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.createAdminDelistedProduct
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class CatalogsAdminDelistedProductDelistCriteriaCheckerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var criteriaChecker: CatalogsAdminDelistedProductDelistCriteriaChecker

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
    }

    @Test
    fun `return true if the product is delisted`() {
        // return false if the product is never delisted
        assertCheckerResult(false)

        serviceEventFixture.createAdminDelistedProduct(
            brandToken = brand.token,
            productToken = productToken,
            delistedByUserToken = brand.ownerUserToken!!,
        )
        assertCheckerResult(true)
    }

    @Test
    fun `return false if the product is relisted`() {
        serviceEventFixture.createAdminDelistedProduct(
            brandToken = brand.token,
            productToken = productToken,
            delistedByUserToken = brand.ownerUserToken!!,
            relistedAt = clock.currentDateTime(),
            relistComment = "hey yo",
            relistedByUserToken = Token.generate(),
        )
        assertCheckerResult(false)

        // return true if the product is re-delisted
        serviceEventFixture.createAdminDelistedProduct(
            brandToken = brand.token,
            productToken = productToken,
            delistedByUserToken = brand.ownerUserToken!!,
            delistedAt = clock.currentDateTime().plusDays(1),
        )
        assertCheckerResult(true)
    }

    private fun assertCheckerResult(delisted: Boolean) {
        val shouldBeDelisted = transactor.callPrimaryReadOnly { session ->
            criteriaChecker.shouldBeDelisted(session, productToken)
        }
        assertThat(shouldBeDelisted).isEqualTo(delisted)
    }
}
