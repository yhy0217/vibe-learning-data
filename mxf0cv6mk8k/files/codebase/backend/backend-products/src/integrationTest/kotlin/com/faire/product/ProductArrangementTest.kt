package com.faire.product

import com.faire.api.isForbidden
import com.faire.api.isSessionException
import com.faire.brand.shop_preferences.updateShopPreferences
import com.faire.capabilities.FakeCapabilitiesS2sClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.api.ProductApi
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.RearrangeProductsRequest
import com.faire.proto.data.ShopPreferences
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.maker_editor.MakerEditorUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class ProductArrangementTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var testScenarioFactory: TenProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var capabilitiesS2sClient: FakeCapabilitiesS2sClient

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var productRelativePositionCRUDService: ProductRelativePositionCRUDService

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var products: List<Product>

    @Before
    fun setup() {
        val scenario = testScenarioRunner.setup(testScenarioFactory)
        brand = scenario.brand
        brandUser = scenario.brandUser
        products = scenario.products

        searchServiceClient.overrideProductsByBrand(
            brand = brand.token!!.toToken(),
            productTokens = products.map { it.token!!.toToken() },
        )
    }

    @Test
    fun `rearrange products top down`() {
        val productTokenList = products.map { it.token!! }

        // Now view fetch the products as a brand. The order should be the order they were created int
        var response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).isEqualTo(productTokenList)

        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        // re arrange a few at the top
        brandUser.rearrangeProducts(
            RearrangeProductsRequest(
                productTokens = listOf(productTokenList[2], productTokenList[1], productTokenList[0]),
            ),
        )

        // Now verify those show up at the top
        response = brandUser.marketplaceArrangement(brand.token!!.toToken())

        assertThat(response.products.map { it.token }).containsExactly(
            productTokenList[2],
            productTokenList[1],
            productTokenList[0],
            productTokenList[9],
            productTokenList[8],
            productTokenList[7],
            productTokenList[6],
            productTokenList[5],
            productTokenList[4],
            productTokenList[3],
        )

        val newProductOrder = productTokenList.shuffled()
        // Now rearrange all products
        brandUser.rearrangeProducts(RearrangeProductsRequest(productTokens = newProductOrder))

        response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).isEqualTo(newProductOrder)
    }

    @Test
    fun `rearrange products updates DbProductRelativePosition`() {
        val productTokenList = products.map { it.token!! }
        val productsToRearrange = listOf(productTokenList[2], productTokenList[1], productTokenList[0])

        brandUser.rearrangeProducts(
            RearrangeProductsRequest(
                productTokens = productsToRearrange,
            ),
        )

        transactor.callPrimary { session ->
            val dbRelativePositions = productRelativePositionCRUDService.findByProductTokens(
                session = session,
                productTokens = productTokenList.map { it.toToken() },
            )
            assertThat(dbRelativePositions.map { it.productToken.id }).containsExactlyInAnyOrderElementsOf(productTokenList)

            // When a product is created in the product manager, it is moved to the top position.
            // If no other products exist for the brand, the top position is set to 1.
            // Each product created after that will subtract 1 from the current top position.
            // So, by creating 10 products, their relative positions go from 1 to -8
            // By rearranging the first 3 products to the top, their relative positions should be -11, -10, -9

            assertThat(
                dbRelativePositions.single { it.productToken.id == productTokenList[2] }.makerRelativePosition,
            ).isEqualTo(-11L)

            assertThat(
                dbRelativePositions.single { it.productToken.id == productTokenList[1] }.makerRelativePosition,
            ).isEqualTo(-10L)

            assertThat(
                dbRelativePositions.single { it.productToken.id == productTokenList[0] }.makerRelativePosition,
            ).isEqualTo(-9L)
        }
    }

    @Test
    fun `rearrange products with arbitrary starting positions`() {
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))
        val productTokenList = products.map { it.token!! }

        // Now view fetch the products as a brand. The order should be the order they were created in
        var response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).containsExactlyElementsOf(productTokenList.reversed())

        val sortedList = productTokenList.sorted()

        // re arrange a few at the top
        brandUser.rearrangeProducts(RearrangeProductsRequest(productTokens = sortedList))

        // Now verify those show up at the top
        response = brandUser.marketplaceArrangement(brand.token!!.toToken())

        assertThat(response.products.map { it.token }).containsExactlyElementsOf(sortedList)
    }

    @Test
    fun `partial catalog arrangement, anchoring at start works`() {
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        val unsortedSearchResponse = brandUser.marketplaceArrangement(brand.token!!.toToken())
        val unsortedProductTokenList = unsortedSearchResponse.products.map { it.token!! }

        val partialSortedList = listOf(
            unsortedProductTokenList[3],
            unsortedProductTokenList[2],
            unsortedProductTokenList[1],
        )

        brandUser.rearrangeProducts(RearrangeProductsRequest(productTokens = partialSortedList))
        with(brandUser.marketplaceArrangement(brand.token!!.toToken())) {
            val defaultOrderList = unsortedProductTokenList - partialSortedList
            assertThat(products).extracting<String> { it.token!! }.containsExactly(
                *(partialSortedList + defaultOrderList).toTypedArray(),
            )
        }

        val anchoredProduct0List = listOf(unsortedProductTokenList[0])

        brandUser.rearrangeProducts(RearrangeProductsRequest(productTokens = anchoredProduct0List))
        with(brandUser.marketplaceArrangement(brand.token!!.toToken())) {
            val defaultOrderList = unsortedProductTokenList - partialSortedList - anchoredProduct0List
            assertThat(products).extracting<String> { it.token!! }.containsExactly(
                *(anchoredProduct0List + partialSortedList + defaultOrderList).toTypedArray(),
            )
        }
    }

    @Test
    fun `brands can not edit another brand's product arrangement`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUser = brandUserTesterFactory.signUp(otherBrand.token!!)

        val unsortedSearchResponse = brandUser.marketplaceArrangement(brand.token!!.toToken())
        val unsortedProductTokenList = unsortedSearchResponse.products.map { it.token!! }

        val partialSortedList = listOf(
            unsortedProductTokenList[3],
            unsortedProductTokenList[2],
            unsortedProductTokenList[1],
        )

        // Attempt to sort the first brand's products
        assertThatThrownBy {
            otherBrandUser.rearrangeProducts(RearrangeProductsRequest(partialSortedList), brandToken = brand.token!!)
        }.isSessionException()
    }

    @Test
    fun `maker editor can edit a brand product arrangement without brand membership`() {
        val makerEditor = makerEditorUserTesterFactory.create()
        capabilitiesS2sClient.setUserCapabilities(
            makerEditor.userToken.toToken(),
            setOf(CapabilityEnum.GENERAL_USER, CapabilityEnum.MANAGE_CATALOG_PRODUCTS),
        )
        val productTokens = products.take(3).map { it.token!! }

        assertThatCode {
            makerEditor.api<ProductApi>().rearrangeProducts(
                brandToken = brand.token!!.toToken(),
                productArrangement = RearrangeProductsRequest(productTokens = productTokens),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `maker editor without manage catalog products capability cannot edit a brand product arrangement`() {
        val makerEditor = makerEditorUserTesterFactory.create()
        capabilitiesS2sClient.setUserCapabilities(
            makerEditor.userToken.toToken(),
            setOf(CapabilityEnum.GENERAL_USER, CapabilityEnum.DEFAULT_EMPLOYEE),
        )
        val productTokens = products.take(3).map { it.token!! }

        assertThatThrownBy {
            makerEditor.api<ProductApi>().rearrangeProducts(
                brandToken = brand.token!!.toToken(),
                productArrangement = RearrangeProductsRequest(productTokens = productTokens),
            )
        }.isForbidden()
    }

    @Test
    fun `framework employee without default employee capability cannot edit another brand product arrangement`() {
        val employee = adminUserTesterFactory.createWithMultipleRole(
            roles = listOf(UserRole.ADMIN, UserRole.MAKER),
        )
        capabilitiesS2sClient.setUserCapabilities(
            employee.userToken.toToken(),
            setOf(CapabilityEnum.GENERAL_USER, CapabilityEnum.MANAGE_CATALOG_PRODUCTS),
        )
        val productTokens = products.take(3).map { it.token!! }

        assertThatThrownBy {
            employee.api<ProductApi>().rearrangeProducts(
                brandToken = brand.token!!.toToken(),
                productArrangement = RearrangeProductsRequest(productTokens = productTokens),
            )
        }.isForbidden()
    }
}
