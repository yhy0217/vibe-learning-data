package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.endpoint.GetProductPreviewAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class GetProductPreviewActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var catalogsTestScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(catalogsTestScenarioFactory)
        brandUser = testScenario.brandUserTester
        retailerUser = testScenario.retailerUserTester
    }

    @Test
    fun `returns empty response when product not found`() {
        // when
        val response = brandUser.action<GetProductPreviewAction>().getProductPreview("non-existent-token")

        // then
        assertThat(response.productPreview).isNull()
    }

    @Test
    fun `returns empty response when product is not published`() {
        // given
        val product = productBuilderProvider.get().build(brandUser.brand)
        // Product is created as DRAFT by default, but we need to persist it to ensure it's in the catalogs database
        val draftProduct = brandUser.updateProduct(product.copy(lifecycleState = DRAFT)).product!!

        // when
        val response = brandUser.action<GetProductPreviewAction>().getProductPreview(draftProduct.token!!)

        // then
        assertThat(response.productPreview).isNull()
    }

    @Test
    fun `returns full preview for published product as maker`() {
        // given
        val product = productBuilderProvider.get().build(brandUser.brand)
        val publishedProduct = brandUser.updateProduct(product.copy(lifecycleState = PUBLISHED)).product!!

        // when
        val response = brandUser.action<GetProductPreviewAction>().getProductPreview(publishedProduct.token!!)

        // then
        assertThat(response.productPreview).isNotNull()
        with(response.productPreview!!) {
            assertThat(token).isEqualTo(publishedProduct.token)
            assertThat(name).isEqualTo(publishedProduct.name)
            assertThat(description).isEqualTo(publishedProduct.description)
            assertThat(bestImage).isNotNull()
            assertThat(unavailable).isFalse()
        }
    }

    @Test
    fun `returns full preview for published product as retailer`() {
        // given
        val product = productBuilderProvider.get().build(brandUser.brand)
        val publishedProduct = brandUser.updateProduct(product.copy(lifecycleState = PUBLISHED)).product!!

        // when
        val response = retailerUser.action<GetProductPreviewAction>().getProductPreview(publishedProduct.token!!)

        // then
        assertThat(response.productPreview).isNotNull()
        with(response.productPreview!!) {
            assertThat(token).isEqualTo(publishedProduct.token)
            assertThat(name).isEqualTo(publishedProduct.name)
            assertThat(description).isEqualTo(publishedProduct.description)
            assertThat(bestImage).isNotNull()
            assertThat(unavailable).isFalse()
        }
    }
}
