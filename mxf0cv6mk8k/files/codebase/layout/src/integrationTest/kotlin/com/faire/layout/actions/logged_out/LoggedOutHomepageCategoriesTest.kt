package com.faire.layout.actions.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.AnonymousUserTester
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutHomepageCategoriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `should return empty list when no categories have images`() {
        val response = anonymousUserTester.apiLoggedOutHomepageCategories()
        assertThat(response.categoryItems).isEmpty()
    }

    @Test
    fun `should have valid category items structure when categories exist`() {
        val categoryImages = listOf(
            testSetupHelper.createImage(
                imagePath = "pet-square.jpg",
                tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
            ),
        )

        val petCategory = testSetupHelper.serviceEventFixture.getCategoryTreeNode("pets")
        testSetupHelper.serviceEventFixture.updateCategoryTreeNode(petCategory.token) { event ->
            event.copy(images = categoryImages.toSet())
        }

        val response = anonymousUserTester.apiLoggedOutHomepageCategories()

        assertThat(response.categoryItems).hasSize(1)

        assertThat(response.categoryItems[0].categoryName).isEqualTo("Pets")
        assertThat(response.categoryItems[0].categoryImage!!.url).isEqualTo(categoryImages[0].url)
        assertThat(response.categoryItems[0].categoryLink).isNotNull().startsWith("/category/Pets")
    }
}
