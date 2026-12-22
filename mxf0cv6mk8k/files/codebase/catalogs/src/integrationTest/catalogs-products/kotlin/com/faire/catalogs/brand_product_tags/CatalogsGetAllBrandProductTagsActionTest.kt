package com.faire.catalogs.brand_product_tags

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.getAllBrandProductTags
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers the HTTP/action wiring (session auth, request/response serialization) for the
 * `GetAllBrandProductTagsAction` ingress. [BrandProductTagManager]'s query, pagination, and
 * validation behavior is covered at the component-test level in [BrandProductTagManagerTest].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class CatalogsGetAllBrandProductTagsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        product = testScenario.product
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
    }

    @Test
    fun `should get all brand product tags for the authenticated brand`() {
        brandUserTester.createBrandProductTag(
            productToken = product.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1", "tag-2", "tag-3"),
            ),
        )

        val response = brandUserTester.getAllBrandProductTags(
            pageSize = 20,
        )

        assertThat(response.brandProductTags.map { it.name }).containsExactlyInAnyOrder("tag-1", "tag-2", "tag-3")
        assertThat(response.brandProductTags.map { it.brandToken }).allMatch { it == brand.token.id }
    }
}
