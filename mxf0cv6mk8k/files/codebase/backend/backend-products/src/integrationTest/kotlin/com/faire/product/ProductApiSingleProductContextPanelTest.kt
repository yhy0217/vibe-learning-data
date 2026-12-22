package com.faire.product

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.api.ProductContextPanelFeatureTestModule
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.test.BrandBuilder
import com.faire.test.feature.FeatureTestModules
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)
@MiskTest(startService = true)
internal class ProductApiSingleProductContextPanelTest {
    @MiskTestModule
    private val module = FeatureTestModules.combine(
        ProductReadFeatureTestModule,
        ProductReadBrandUsersFeatureTestModule,
        ProductContextPanelFeatureTestModule,
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `get single product context panel for basic product`() {
        val product = productBuilderProvider.get()
            .setName("Kale Soup")
            .setDescription("Experience the joy of nourishing your body with our ready-to-eat vegan Kale Soup")
            .setImages(listOf(Image(url = "https://images.com/product", type = Image.Type.HERO)))
            .build(brand)

        with(brandUser.getSingleProductContextPanel(product.token!!.toToken())) {
            assertThat(token).isEqualTo(product.token)
            assertThat(title).isEqualTo(product.name)
            assertThat(description).isEqualTo(product.description)
            assertThat(imageUrl).isEqualTo(BackendProductImageSelector.selectProductImage(product)!!.url)
            assertThat(inventoryStatusText).isNull()
            assertThat(details).isEmpty()
            assertThat(productPageUrl).startsWith("https://www.faire.com/brand-portal/my-shop/products/${product.token}")
        }
        with(retailerUser.getSingleProductContextPanel(product.token!!.toToken())) {
            assertThat(token).isEqualTo(product.token)
            assertThat(title).isEqualTo(product.name)
            assertThat(description).isEqualTo(product.description)
            assertThat(imageUrl).isEqualTo(BackendProductImageSelector.selectProductImage(product)!!.url)
            assertThat(inventoryStatusText).isNull()
            assertThat(details).isEmpty()
            assertThat(productPageUrl).startsWith("https://www.faire.com/product/${product.token}")
        }
    }
}
