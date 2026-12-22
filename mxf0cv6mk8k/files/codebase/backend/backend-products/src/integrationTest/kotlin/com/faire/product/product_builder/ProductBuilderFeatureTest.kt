package com.faire.product.product_builder

import com.faire.brand.BrandBuilderEntitiesTestModule
import com.faire.brand.BrandBuilderFeatureTestModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.ProductBuilderEntitiesTestModule
import com.faire.product.ProductBuilderFeatureTestModule
import com.faire.test.BrandBuilder
import com.faire.test.TestFixtures
import com.faire.test.feature.FeatureTestModules
import com.faire.test.feature.testers.UserTestersTestModule
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@MiskTest(startService = true)
internal class ProductBuilderFeatureTest {
    @MiskTestModule
    private val module = FeatureTestModules.combine(
        BrandBuilderFeatureTestModule,
        ProductBuilderFeatureTestModule,
        BrandBuilderEntitiesTestModule,
        ProductBuilderEntitiesTestModule,
        UserTestersTestModule,
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testFixtures: TestFixtures

    @Test
    fun `build replicates a product for the brand`() {
        val brand = brandBuilderProvider.get().create()

        val product = productBuilderProvider.get()
            .setName("Feature rule candle")
            .build(brand)

        assertThat(product.token).isNotNull()
        assertThat(product.brandToken).isEqualTo(brand.token)
        assertThat(product.name).isEqualTo("Feature rule candle")
    }

    @Test
    fun `test fixtures create a product for a created brand`() {
        val brand = brandBuilderProvider.get().create()

        val product = testFixtures.createProduct(brand = brand, name = "Fixture mug")

        assertThat(product.token).isNotNull()
        assertThat(product.brandToken).isEqualTo(brand.token)
        assertThat(product.name).isEqualTo("Fixture mug")
    }
}
