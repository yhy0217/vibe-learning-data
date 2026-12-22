package com.faire.catalogs.products

import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.product.ProductBuilder
import com.faire.product.ProductOwnershipChecker
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.testing.OpenForTesting
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductOwnershipCheckerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productOwnershipChecker: ProductOwnershipChecker

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `can successfully check if brand is owner of product`() {
        val action = brandUser.action<CheckProductOwnerAction>()

        action.checkProductOwner(product.token!!.toToken())
    }

    @Test
    fun `check if brand is owner of not owned product throws SessionException`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUser = brandUserTesterFactory.signUp(otherBrand)

        val otherBrandAction = otherBrandUser.action<CheckProductOwnerAction>()
        assertThatThrownBy {
            otherBrandAction.checkProductOwner(product.token!!.toToken())
        }.isSessionException()
    }

    @Test
    fun `optionsBelongToProduct is true for the product's own options`() {
        val optionTokens = product.options.mapToSet { it.token!!.toToken<PRODUCT_OPTION>() }

        assertThat(productOwnershipChecker.optionsBelongToProduct(product.token!!.toToken(), optionTokens)).isTrue()
    }

    @Test
    fun `optionsBelongToProduct is false when an option belongs to another product`() {
        val otherProduct = productBuilderProvider.get().build(brand)
        val optionTokens = (product.options + otherProduct.options).mapToSet { it.token!!.toToken<PRODUCT_OPTION>() }

        assertThat(productOwnershipChecker.optionsBelongToProduct(product.token!!.toToken(), optionTokens)).isFalse()
    }

    /** Small test action to validate that we correctly check brand ownership via session */
    @Singleton
    @TagProductArea(ProductArea.TEST)
    @OpenForTesting
    class CheckProductOwnerAction @Inject internal constructor(
        private val sessionDataProvider: SessionDataProvider,
        private val productOwnershipChecker: ProductOwnershipChecker,
    ) : WebAction {
        @Get("/test/is_brand_owner")
        @ResponseContentType(MediaTypes.APPLICATION_JSON)
        fun checkProductOwner(@QueryParam("product_token") productToken: Token<PRODUCT>): Brand {
            val sessionData = sessionDataProvider.getOrThrow()
            productOwnershipChecker.checkProductOwner(sessionData, productToken)
            return Brand()
        }
    }
}
