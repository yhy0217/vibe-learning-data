package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.actions.shop_integration.updateProductPrices
import com.faire.catalogs.products.endpoint.BulkDeleteProductsAction
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.proto.data.BulkDeleteProductsRequest
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.InternalProductOption
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductManagerProductChangeSourceContextTest {

    @MiskTestModule
    val module = Modules.override(TestCatalogsAppModule, CatalogsRPCServiceClientTestModule).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        clock.setNow(DateTime(2020, 1, 1, 0, 0))
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)

        productChangeSourceContext.reset()
    }

    @Test
    fun `when a product is updated via the internal API, ProductCreationSource is passed to ProductChangeSourceContext`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val productOptionToken = product.options.single().token!!

        val optionPrices = mapOf(
            productOptionToken to InternalProductOptionPricesUpdate(
                prices = listOf(
                    InternalProductOption.Price(
                        wholesalePrice = moneyOf(5_00L, currencyCode = "USD"),
                        retailPrice = moneyOf(10_00L, currencyCode = "USD"),
                    ),
                ),
            ),
        )

        productChangeSourceContext.reset()

        catalogsRPCServiceClient.updateProductPrices(productToken, optionPrices)

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = null,
                createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                createdWithApiPartnerToken = null,
            ),
            null, // cleaned after update
        )
    }

    @Test
    fun `when bulk deleting products, ProductCreationSource is passed to ProductChangeSourceContext`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        productChangeSourceContext.reset()

        brandUser.action<BulkDeleteProductsAction>().bulkDeleteProducts(
            brandToken = brand.token,
            request = BulkDeleteProductsRequest(
                productTokens = listOf(product1.token!!, product2.token!!),
            ),
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = brandUser.basicUser.token?.toToken(),
                createdWith = Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
                createdWithApiPartnerToken = null,
            ),
            null, // cleaned after deletion
        )
    }
}
