package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductInformation.ProductInformationCategory
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.TaxonomyTypeSuggestionsRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.getCategoryListsForTaxonomyType
import com.faire.taxonomy.getProductTypeSuggestions
import com.faire.taxonomy.getTaxonomyTypesForCategory
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

// This test is to verify we are getting the correct information for categories
@TagProductArea(ProductArea.TAXONOMY)
@ShareInjectorByModule(moduleName = "ProductInformationScenarioModules")
internal class ProductInformationForCategoryTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductInformationScenarioModules)
        .build()

    @Inject
    private lateinit var testScenarioFactory: ProductInformationTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var shirtTaxonomyType: TaxonomyType
    private lateinit var shoesTaxonomyType: TaxonomyType
    private lateinit var socksTaxonomyType: TaxonomyType

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brandUser = testScenario.brandUser

        shirtTaxonomyType = testScenario.shirtTaxonomyType
        shoesTaxonomyType = testScenario.shoesTaxonomyType
        socksTaxonomyType = testScenario.socksTaxonomyType
    }

    @Test
    fun `get taxonomy types for category includes product information categories`() {
        val pillowResponse = brandUser.getTaxonomyTypesForCategory("home_living|bedding|pillows")
        assertThat(pillowResponse.productInformationCategories).isEmpty()

        val apparelResponse = brandUser.getTaxonomyTypesForCategory("men|apparel|shirts")
        assertThat(apparelResponse.productInformationCategories.single()).isEqualTo(ProductInformationCategory.APPAREL)

        val footwearResponse = brandUser.getTaxonomyTypesForCategory("men|footwear|shoes")
        assertThat(footwearResponse.productInformationCategories.single()).isEqualTo(ProductInformationCategory.FOOTWEAR)

        val socksResponse = brandUser.getTaxonomyTypesForCategory("men|footwear|socks")
        assertThat(socksResponse.productInformationCategories.single()).isEqualTo(ProductInformationCategory.FOOTWEAR)
    }

    @Test
    fun `get category lists includes product information categories`() {
        val pillowType = brandUser.getTaxonomyTypesForCategory("home_living|bedding|pillows")
            .taxonomyTypes
            .first()
            .taxonomyType!!

        val pillowResponse = brandUser.getCategoryListsForTaxonomyType(pillowType.token!!)
        assertThat(pillowResponse.productInformationCategories).isEmpty()

        val apparelResponse = brandUser.getCategoryListsForTaxonomyType(shirtTaxonomyType.token!!)
        assertThat(apparelResponse.productInformationCategories.single()).isEqualTo(ProductInformationCategory.APPAREL)

        val shoesResponse = brandUser.getCategoryListsForTaxonomyType(shoesTaxonomyType.token!!)
        assertThat(shoesResponse.productInformationCategories.single()).isEqualTo(ProductInformationCategory.FOOTWEAR)

        val socksResponse = brandUser.getCategoryListsForTaxonomyType(socksTaxonomyType.token!!)
        assertThat(socksResponse.productInformationCategories).containsExactlyInAnyOrder(
            ProductInformationCategory.APPAREL,
            ProductInformationCategory.FOOTWEAR,
        )
    }

    @Test
    fun `suggested product types include product information categories`() {
        val blanketRequest = buildRequest("blanket")
        val blanketResponse = brandUser.getProductTypeSuggestions(blanketRequest)
        with(blanketResponse.suggestedTaxonomyTypes.first()) {
            assertThat(taxonomyType!!.name).isEqualTo("Blanket")
            assertThat(categoryBreadcrumbs.single().categories).containsExactly(
                "Home & Living",
                "Bedding",
                "Blankets & Duvets",
            )
            assertThat(productInformationCategories).isEmpty()
        }

        val shirtRequest = buildRequest("shirt")
        val shirtResponse = brandUser.getProductTypeSuggestions(shirtRequest)
        with(shirtResponse.suggestedTaxonomyTypes.first()) {
            assertThat(taxonomyType!!.name).isEqualTo("Men's Shirts")
            assertThat(categoryBreadcrumbs.single().categories).containsExactly(
                "Men",
                "Apparel",
                "Shirts",
            )
            assertThat(productInformationCategories).containsExactly(ProductInformationCategory.APPAREL)
        }
    }

    private fun buildRequest(query: String): TaxonomyTypeSuggestionsRequest {
        return TaxonomyTypeSuggestionsRequest(
            query = query,
        )
    }
}
