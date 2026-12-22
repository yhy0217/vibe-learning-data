package com.faire.product.wire.response_filters

import com.faire.category.CategoryTestUtils
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.images.uploadImage
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.TestLayoutGenerator
import com.faire.orders.advanceToDelivered
import com.faire.orders.buy_it_again.getBuyItAgainProducts
import com.faire.orders.flash_sales.FlashSaleBrandBuilder
import com.faire.orders.flash_sales.FlashSaleFlowTestUtils
import com.faire.orders.flash_sales.getFlashSaleResponse
import com.faire.orders.getRetailerOrderDetails
import com.faire.orders.submitOrder
import com.faire.pdp.BackendProductPageModule
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product.ProductDescriptionSettings.PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613
import com.faire.product.getProductPageMoreFromBrandWithLeanResponse
import com.faire.product.getRetailerPdpResponseByToken
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_based_collections.getRetailerProductBasedCollection
import com.faire.product_listing_quality.ProductListingQualityModule
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.bia.client.GetBuyItAgainProductsRequest
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.FlashSaleSetting
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val lowerCaseProductName = "product name"
private const val lowerCaseDescription = "description with name within. product name. perhaps this is okay?"
private const val capitalizedLowerCaseDescription = "Description with name within. Product name. Perhaps this is okay?"
private const val upperCaseDescription = "COMPLETELY UPPERCASE DESCRIPTION. 0 LOWERCASE LETTERS!"
private const val capitalizedUpperCaseDescription = "Completely uppercase description. 0 lowercase letters!"
private const val capitalizedProductName = "Product Name"

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductTextCapitalizationFilterTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(
            BackendExclusivityAgreementModule,
            ProductListingQualityModule,
        )
        .addOverrideModules(
            BackendExclusivityAgreementModule,
            BackendProductPageModule,
        )
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var flashSaleBrandBuilderProvider: Provider<FlashSaleBrandBuilder>

    @Inject
    private lateinit var flashSaleTestUtils: FlashSaleFlowTestUtils

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testScenarioFactory: CapitalizationTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBasedCollectionTestUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var layoutGenerator: TestLayoutGenerator

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var lowerCaseProduct: Product
    private lateinit var upperCaseProduct: Product

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        retailerUser = testScenario.retailerUser
        lowerCaseProduct = testScenario.lowerCaseProduct
        upperCaseProduct = testScenario.upperCaseProduct
    }

    @Test
    fun `name capitalization filter is applied in product proto, respects setting`() {
        assertThat(getProductNameByToken(lowerCaseProduct.token!!)).isEqualTo(capitalizedProductName)
    }

    @Test
    fun `name having letter accent with capitalization filter is applied in product proto`() {
        val lowerCaseAccentedProductName = "product näme"
        val capitalizedAccentedProductName = "Product Näme"

        val lowerCaseAccentedProduct = productBuilderProvider.get()
            .setName(lowerCaseAccentedProductName)
            .build(brand)

        assertThat(getProductNameByToken(lowerCaseAccentedProduct.token!!)).isEqualTo(capitalizedAccentedProductName)
    }

    @Test
    fun `description is capitalized in product proto`() {
        val lowerCaseDescription = "-First letter \nfirst letter \n-first letter \n- first letter"

        val lowerCaseDescriptionProduct = productBuilderProvider.get()
            .setDescription(lowerCaseDescription)
            .build(brand)

        assertThat(
            retailerUser
                .getRetailerPdpResponseByToken(lowerCaseDescriptionProduct.token!!)
                .product!!.details!!.description!!.translated,
        ).isEqualTo(lowerCaseDescription)
    }

    @Test
    fun `description is capitalized in ProductsResponse proto`() {
        val lowerCaseDescription = "-First letter \nfirst letter \n-first letter \n- first letter"

        val lowerCaseDescriptionProduct = productBuilderProvider.get()
            .setDescription(lowerCaseDescription)
            .build(brand)

        assertThat(
            retailerUser.getRetailerPdpResponseByToken(lowerCaseDescriptionProduct.token!!)
                .product!!
                .details!!
                .description!!
                .translated,
        ).isEqualTo(lowerCaseDescription)
    }

    @Test
    fun `name capitalization filter is applied in ProductsResponse proto`() {
        val lowerCaseNameProduct = productBuilderProvider.get()
            .setName(lowerCaseProductName)
            .build(brand)

        assertThat(
            retailerUser.getRetailerPdpResponseByToken(lowerCaseNameProduct.token!!)
                .product!!
                .name!!
                .translated,
        ).isEqualTo(capitalizedProductName)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `text capitalization filter is applied for description in pdp proto`() {
        val pdpResponse = retailerUser.getRetailerPdpResponseByToken(productToken = lowerCaseProduct.token!!)
        assertThat(pdpResponse.product!!.name!!.translated).isEqualTo(capitalizedProductName)
        assertThat(pdpResponse.product!!.details!!.description!!.translated).isEqualTo(capitalizedLowerCaseDescription)
    }

    // The test above already tests if setting is off
    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `text capitalization filter is applied for all-lower-case description in pdp proto`() {
        val pdpResponse = retailerUser.getRetailerPdpResponseByToken(productToken = lowerCaseProduct.token!!)
        assertThat(pdpResponse.product!!.name!!.translated).isEqualTo(capitalizedProductName)
        assertThat(pdpResponse.product!!.details!!.description!!.translated).isEqualTo(capitalizedLowerCaseDescription)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `text capitalization filter is applied for all-upper-case description in pdp proto`() {
        val pdpResponse = retailerUser.getRetailerPdpResponseByToken(productToken = upperCaseProduct.token!!)
        assertThat(pdpResponse.product!!.name!!.translated).isEqualTo(capitalizedProductName)
        assertThat(pdpResponse.product!!.details!!.description!!.translated).isEqualTo(capitalizedUpperCaseDescription)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brands do not see capitalization in pdp proto`() {
        val lowerCaseProductName = "product name"

        val lowerCaseProduct = productBuilderProvider.get()
            .setName(lowerCaseProductName)
            .build(brand)

        val pdpResponse = brandUser.getRetailerPdpResponseByToken(productToken = lowerCaseProduct.token!!)
        assertThat(pdpResponse.product!!.name!!.translated).isEqualTo(lowerCaseProductName)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `text capitalization filter is applied in more-from-brand proto`() {
        settingsMutator.writeSingleValue(MFB_SEARCH_MIGRATION_260707, false)
        layoutGenerator.generateGlobalLayouts()
        // need second product
        productBuilderProvider.get()
            .setName(lowerCaseProduct.name!!.uppercase())
            .addVariations("Size", "S", "M")
            .setUnitMultiplier(1L)
            .setTaxonomyType(lowerCaseProduct.taxonomyType!!.name!!)
            .build(brand)

        assertThat(
            retailerUser.getProductPageMoreFromBrandWithLeanResponse(lowerCaseProduct.token!!)
                .renderableProductTiles
                .first()
                .productInfo!!
                .name!!
                .value_,
        ).isEqualTo(capitalizedProductName)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `text capitalization filter is applied in enhanced order item proto`() {
        val orderTester = retailerUser.submitOrder(lowerCaseProduct)
        val orderToken = orderTester.getOrder().token
        val preShippingOrderDetails = retailerUser.getRetailerOrderDetails(
            orderToken = orderToken!!,
            brandToken = brand.token!!,
        )

        assertThat(preShippingOrderDetails.items.single().productName).isEqualTo(capitalizedProductName)
    }

    @Test
    fun `text capitalization filter is applied in FlashSaleItem proto`() {
        settingsMutator.writeSingleValue(FlashSaleSetting.FLASH_SALES_ENABLED, true)

        val brand = flashSaleBrandBuilderProvider.get().build()

        val lowerCaseProduct = productBuilderProvider.get()
            .setName(lowerCaseProductName)
            .setUnitMultiplier(5L)
            .build(brand)

        val lowerCaseFlashSale = flashSaleTestUtils.createFlashSale(lowerCaseProduct, retailerUser = retailerUser)
        with(retailerUser.getFlashSaleResponse(lowerCaseFlashSale.token!!).flashSales.values.first().items.first()) {
            assertThat(productName).isEqualTo(capitalizedProductName)
            assertThat(productDescription).isEqualTo(lowerCaseProduct.description)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `text capitalization filter is applied in LeanProductTile protos in a Product Based Collection`() {
        val collectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionTestUtils.createProductBasedCollectionProto(
                products = listOf(lowerCaseProduct),
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val productTile = retailerUser.getRetailerProductBasedCollection(collectionToken).productTiles.single()
        assertThat(productTile.product?.name).isEqualTo(capitalizedProductName)
    }

    @Test
    fun `capitalization filter is applied in buy it again product proto`() {
        retailerUser.submitOrder(lowerCaseProduct).advanceToDelivered()

        val response = retailerUser.getBuyItAgainProducts(
            GetBuyItAgainProductsRequest(
                brandToken = brand.token,
                fromBuyItAgainCarousel = false,
            ),
        )
        assertThat(response.products.single().product!!.name).isEqualTo(capitalizedProductName)
    }

    @Test
    fun `text capitalization filter skips SKU words`() {
        val lowerCaseTextWithSku = "product text has sku-123"

        val capitalizedLowerCaseNameWithSKU = "Product Text Has sku-123"

        val lowerCaseNameWithSkuProduct = productBuilderProvider.get()
            .setName(lowerCaseTextWithSku)
            .build(brand)

        assertThat(getProductNameByToken(lowerCaseNameWithSkuProduct.token!!)).isEqualTo(capitalizedLowerCaseNameWithSKU)
    }

    @Test
    fun `text capitalization filter skips brand name when it appears with the same letter case in the product text`() {
        val brand = brandBuilderProvider.get()
            .setName("brand name")
            .build()

        val productTextWithSameBrandName = "brand name in product text"

        val capitalizedNameWithUnchangedBrandName = "brand name In Product Text"

        val productTextWithSameBrandNameProduct = productBuilderProvider.get()
            .setName(productTextWithSameBrandName)
            .build(brand)

        assertThat(getProductNameByToken(productTextWithSameBrandNameProduct.token!!))
            .isEqualTo(capitalizedNameWithUnchangedBrandName)
    }

    private fun getProductNameByToken(productToken: String): String? {
        return retailerUser.getRetailerPdpResponseByToken(productToken).product!!.name!!.translated
    }

    private class CapitalizationTestScenario(
        val brand: Brand,
        val brandUser: BrandUserTester,
        val retailerUser: RetailerUserTester,
        val lowerCaseProduct: Product,
        val upperCaseProduct: Product,
    ) : TestScenario {
        class Factory @Inject constructor(
            private val productBuilderProvider: Provider<ProductBuilder>,
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val retailerUserTesterFactory: RetailerUserTester.Factory,
            private val categoryTestUtils: CategoryTestUtils,
            private val settingsMutator: SettingsMutator,
        ) : TestScenarioFactory<CapitalizationTestScenario>() {
            @RunJobs(optInJobCategories = [LAYOUT])
            override fun create(): CapitalizationTestScenario {
                categoryTestUtils.createCategoriesForTest()

                settingsMutator.writeSingleValue(PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613, true)

                val brand = brandBuilderProvider.get().setName("Product").build()
                val brandUser = brandUserTesterFactory.signUp(brand.token!!)
                val retailerUser = retailerUserTesterFactory.signUp()

                val productTaxonomy = "Coffee Beans"

                val lowerCaseProduct = productBuilderProvider.get()
                    .setName(lowerCaseProductName)
                    .setDescription(lowerCaseDescription)
                    .addVariations("Size", "S", "M")
                    .setUnitMultiplier(1L)
                    .setTaxonomyType(productTaxonomy)
                    .build(brand)

                val upperCaseProduct = productBuilderProvider.get()
                    .setName(lowerCaseProductName)
                    .setDescription(upperCaseDescription)
                    .addVariations("Size", "S", "M")
                    .setUnitMultiplier(1L)
                    .setTaxonomyType(productTaxonomy)
                    .build(brand)

                return CapitalizationTestScenario(
                    brand = brand,
                    brandUser = brandUser,
                    retailerUser = retailerUser,
                    lowerCaseProduct = lowerCaseProduct,
                    upperCaseProduct = upperCaseProduct,
                )
            }
        }
    }
}
