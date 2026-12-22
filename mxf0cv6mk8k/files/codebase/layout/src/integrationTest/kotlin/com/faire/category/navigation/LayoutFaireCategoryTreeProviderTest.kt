package com.faire.category.navigation

import com.faire.category.CategoryTreeService
import com.faire.category.FaireCategoryTreeProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Category
import com.faire.proto.data.UserGroup.APPAREL
import com.faire.proto.data.UserGroup.CORE
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@MiskTest(startService = true)
internal class LayoutFaireCategoryTreeProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var categoryTreeService: CategoryTreeService

    @Inject
    private lateinit var faireCategoryTreeProvider: FaireCategoryTreeProvider

    private lateinit var apparelRetailerUser: RetailerUserTester
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        apparelRetailerUser = retailerUserTesterFactory.create()
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    // This test is important to ensure we are filtering nodes during runtime by settings evaluation, do not delete
    fun `only APPAREL tree nodes are visible when when retailer NAVIGATION_TREE_USER_GROUPS is APPAREL`() {
        apparelRetailerUser.inSession {
            val categoryNames = faireCategoryTreeProvider.get(userGroup = APPAREL).generalCategories.map { it.name }
            assertThat(categoryNames).doesNotContain("Women")
            assertThat(categoryNames).contains("Apparel", "Accessories")
        }
    }

    @Test
    // This test is important to ensure we are filtering nodes during runtime by settings evaluation, do not delete
    fun `only CORE tree nodes are visible when retailer NAVIGATION_TREE_USER_GROUPS is CORE`() {
        retailerUser.inSession {
            val categoryNames = faireCategoryTreeProvider.get(userGroup = CORE).generalCategories.map { it.name }
            assertThat(categoryNames).contains("Accessories", "Women")
            assertThat(categoryNames).doesNotContain("Apparel")
        }
    }

    @Test
    fun `categories for CORE retailers are same between CategoryTreeProvider and FaireCategoryTreeProvider`() {
        retailerUser.inSession {
            val coreCategories = categoryTreeService.getTree().generalCategories
            val faireCategories = faireCategoryTreeProvider.get(userGroup = CORE).generalCategories
            assertCategories(faireCategories, coreCategories)
        }
    }

    @Disabled("This test fails because one has Apparel and the other has Women")
    @Test
    fun `categories for APPAREL retailers are same between CategoryTreeProvider and FaireCategoryTreeProvider`() {
        apparelRetailerUser.inSession {
            val apparelCategories = categoryTreeService.getTree().generalCategories
            val faireCategories = faireCategoryTreeProvider.get(userGroup = APPAREL).generalCategories
            assertCategories(faireCategories, apparelCategories)
        }
    }

    @Test
    fun `categories for ALCOHOL retailers are same between CategoryTreeProvider and FaireCategoryTreeProvider`() {
        // TODO(shawn): how to make this a proper alcohol enabled retailer?
        val alcoholEnabledRetailerUser = retailerUserTesterFactory.create()
        alcoholEnabledRetailerUser.inSession {
            val coreCategories = categoryTreeService.getTree().generalCategories
            val faireCategories = faireCategoryTreeProvider.get(userGroup = CORE).generalCategories
            assertCategories(faireCategories, coreCategories)
        }
    }

    @Test
    fun `can get CORE categories as apparel retailer`() {
        apparelRetailerUser.inSession {
            val coreCategories = categoryTreeService.getTree(userGroup = CORE).generalCategories
            val faireCategories = faireCategoryTreeProvider.get(userGroup = CORE).generalCategories
            with(faireCategories.map { it.name }) {
                assertThat(this).contains("Accessories", "Women")
                assertThat(this).doesNotContain("Apparel")
            }

            assertCategories(faireCategories, coreCategories)
        }
    }

    @Test
    fun `can get APPAREL categories as core retailer`() {
        retailerUser.inSession {
            val apparelCategories = categoryTreeService.getTree(userGroup = APPAREL).generalCategories
            val faireCategories = faireCategoryTreeProvider.get(userGroup = APPAREL).generalCategories
            with(faireCategories.map { it.name }) {
                assertThat(this).doesNotContain("Women")
                assertThat(this).contains("Apparel")
            }

            assertCategories(faireCategories, apparelCategories)
        }
    }

    @Test
    fun `getUnfilteredTree includes all path identifiers`() {
        retailerUser.inSession {
            val unfilteredTree = faireCategoryTreeProvider.getUnfilteredTree().generalCategories
            assertThat(unfilteredTree.map { it.name }).contains("Apparel", "Accessories", "Women")
        }
    }

    private fun assertCategories(actualCategories: List<Category>, expectedCategories: List<Category>) {
        // TODO(weichu) update this assertion to assert ordering and recurse on subcategories
        assertThat(actualCategories.map { it.name }).containsExactlyInAnyOrderElementsOf(expectedCategories.map { it.name })
    }
}
