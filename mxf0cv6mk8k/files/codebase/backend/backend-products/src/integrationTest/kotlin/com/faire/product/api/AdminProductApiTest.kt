package com.faire.product.api

import com.faire.api.isForbidden
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductBuilder
import com.faire.product.api.test_rule.AdminProductApiIntegrationTestModule
import com.faire.product.getProduct
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.test.BrandBuilder
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS)
@MiskTest(startService = true)
internal class AdminProductApiTest {
    @MiskTestModule
    private val module = AdminProductApiIntegrationTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var expectedProduct: Product

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().setName("Teapots R Us").build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)

        val productOptionImage = Image(type = Image.Type.PRODUCT, url = "https://example.com/optionImage1.png")
        val productImage = Image(type = Image.Type.HERO, url = "https://example.com/productImage.png")

        expectedProduct = productBuilderProvider.get()
            .setName("First Teapot")
            .setDescription("Teapots are insulated")
            .setTaxonomyType("Home & Kitchen")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        wholesalePrice = moneyOf(117_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(343_00L, CurrencyUnit.USD),
                        images = listOf(productOptionImage),
                    ),
                ),
            )
            .setImages(listOf(productImage))
            .build(brand)
    }

    @Test
    fun `getProduct returns empty AdminProductInfoResponse for admins`() {
        val productToken = expectedProduct.token!!.toToken<PRODUCT>()
        val adminUser = adminUserTesterFactory.getOrCreateDefault()
        val response = adminUser.getProduct(productToken)

        val expectedProductOption = expectedProduct.options.single()

        with(response.brand!!) {
            assertThat(token).isEqualTo(brand.token)
            assertThat(name).isEqualTo(brand.name)
            assertThat(ownerUserToken).isEqualTo(brandUser.userToken)
        }

        with(response.product!!) {
            assertThat(token).isEqualTo(expectedProduct.token)
            assertThat(name).isEqualTo(expectedProduct.name)
            assertThat(description).isEqualTo(expectedProduct.description)
            assertThat(images).isEqualTo(expectedProduct.images)
            assertThat(maxOptionRetailPrice).isEqualTo(expectedProductOption.retailPrice)
            assertThat(maxOptionWholesalePrice).isEqualTo(expectedProductOption.wholesalePrice)
            assertThat(taxonomyType).isEqualTo(expectedProduct.taxonomyType)
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(createdAt).isNotNull().isEqualTo(expectedProduct.createdAt)
            assertThat(updatedAt).isNotNull().isEqualTo(expectedProduct.updatedAt)
            assertThat(options).hasSize(1)
        }

        with(response.product!!.options.single()) {
            assertThat(token).isEqualTo(expectedProductOption.token)
            assertThat(images).isEqualTo(expectedProductOption.images)
            assertThat(wholesalePrice).isEqualTo(expectedProductOption.wholesalePrice)
            assertThat(retailPrice).isEqualTo(expectedProductOption.retailPrice)
        }
    }

    @Test
    fun `getProduct cannot be accessed by non-admins`() {
        val nonAdminUser = retailerUserTesterFactory.create()
        val productToken = expectedProduct.token!!.toToken<PRODUCT>()
        assertThatThrownBy {
            nonAdminUser.api<AdminProductApi>().getProduct(productToken)
        }.isForbidden()
    }
}
