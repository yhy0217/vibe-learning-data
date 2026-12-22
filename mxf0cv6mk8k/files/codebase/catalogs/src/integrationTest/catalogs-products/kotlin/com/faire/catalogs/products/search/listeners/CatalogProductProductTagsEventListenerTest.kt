package com.faire.catalogs.products.search.listeners

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.deleteBrandProductTagAssociation
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogProductProductTagsEventListenerTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var tagToken: Token<BRAND_PRODUCT_TAG>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        productToken = testScenario.product.token!!.toToken()

        tagToken = brandUser.createBrandProductTag(
            productToken = productToken,
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1"),
            ),
        ).brandProductTags.single().token!!.toToken()

        brandProductSearchIndexWork.reset()
    }

    @Test
    @RunJobs
    fun `creating a product tag triggers an update event`() {
        brandUser.createBrandProductTag(
            productToken = productToken,
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-2"),
            ),
        )

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }

    @Test
    @RunJobs
    fun `deleting a product tag triggers an update event`() {
        brandUser.deleteBrandProductTagAssociation(productToken, tagToken)
        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }
}
