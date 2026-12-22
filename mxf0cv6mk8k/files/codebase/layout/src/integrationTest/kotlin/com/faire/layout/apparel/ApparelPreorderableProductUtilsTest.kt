package com.faire.layout.apparel

import com.faire.category.CategoryPathIdentifierSettings.APPAREL_PRODUCTS_PATH_IDENTIFIERS
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class ApparelPreorderableProductUtilsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var apparelPreorderableProductUtils: ApparelPreorderableProductUtils

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(
            APPAREL_PRODUCTS_PATH_IDENTIFIERS,
            listOf("apparel|womens_apparel"),
        )
    }

    @Test
    fun `get apparel taxonomy types and tokens`() {
        val pajamasToken = testSetupHelper.createTaxonomyType("Pajamas").token
        val dressToken = testSetupHelper.createTaxonomyType("Dress").token
        val tuxedoToken = testSetupHelper.createTaxonomyType("Tuxedo").token
        testSetupHelper.createTaxonomyType("Shoes")

        linkCategoryTreeNodeToTaxonomyType(
            listOf("apparel", "apparel|womens_apparel", "apparel|womens_apparel|activewear"),
            taxonomyTypeToken = pajamasToken,
        )
        linkCategoryTreeNodeToTaxonomyType(
            listOf("apparel", "apparel|womens_apparel", "apparel|womens_apparel|activewear"),
            taxonomyTypeToken = dressToken,
        )
        linkCategoryTreeNodeToTaxonomyType(
            listOf("apparel", "apparel|mens_apparel", "apparel|mens_apparel|activewear"),
            taxonomyTypeToken = tuxedoToken,
        )

        // APPAREL_PRODUCTS_PATH_IDENTIFIERS is set to "apparel|womens_apparel".
        // As a result tuxedoToken should not be included because it is not under "apparel|womens_apparel".
        assertThat(apparelPreorderableProductUtils.getApparelTaxonomyTypeTokens())
            .contains(pajamasToken, dressToken)

        assertThat(apparelPreorderableProductUtils.getApparelTaxonomyTypeTokens(excludeAccessoriesCategory = true))
            .contains(pajamasToken, dressToken, tuxedoToken)
    }

    private fun linkCategoryTreeNodeToTaxonomyType(
        pathIdentifiers: List<String>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ) {
        for (pathIdentifier in pathIdentifiers) {
            val categoryTreeNodeEvent = serviceEventFixture.getCategoryTreeNode(pathIdentifier)
            serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
                treeNodeTokens = listOf(categoryTreeNodeEvent.token),
                taxonomyTypeToken = taxonomyTypeToken,
            )
        }
    }
}
