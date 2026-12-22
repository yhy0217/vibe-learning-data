package com.faire.layout.product_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.toToken
import com.faire.layout.OnClickEventNames.PDP_SHOP_BY_ATTRIBUTES
import com.faire.layout.TestSetupHelper
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import jakarta.inject.Inject

private const val FIT = "Fit"
private const val AESTHETIC = "Aesthetic"

/**
 * Seeds the `women|apparel|jeans` C3 with the filterable Fit and Aesthetic attributes and a brand, then
 * lets tests tag a jeans product with attribute values ([buildJeansProductWithAttributes]) and stock the
 * category's search results for a given attribute value ([buildProducts]) — the fixture the product-page
 * women's apparel "More {attribute} styles" carousel needs to render.
 *
 * Used by [ProductPageWomensApparelAttributesRecommenderTest]. Callers set up
 * [com.faire.layout.categories.CategoriesTestScenario] first; it lives in the test target, not this
 * helper.
 */
internal class ProductPageWomensApparelFixture @Inject constructor(
    private val testSetupHelper: TestSetupHelper,
    private val searchServiceClient: TestSearchServiceClient,
    private val filterKeyFactory: SupportedCatNavFilterKeyFactory,
) {
    lateinit var brand: BrandEvent
        private set
    lateinit var fitAttribute: TaxonomyAttributeEvent
        private set
    lateinit var unisexFit: TaxonomyAttributeValueEvent
        private set
    lateinit var missyFit: TaxonomyAttributeValueEvent
        private set
    lateinit var bohemianAesthetic: TaxonomyAttributeValueEvent
        private set

    private lateinit var aestheticAttribute: TaxonomyAttributeEvent
    private lateinit var plusSizeFit: TaxonomyAttributeValueEvent
    private lateinit var casualAesthetic: TaxonomyAttributeValueEvent
    private lateinit var outdoorAesthetic: TaxonomyAttributeValueEvent

    fun seed() {
        val taxonomyType = testSetupHelper.createTaxonomyType(name = JEANS)

        val womenCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women",
            englishDisplayName = "Women",
            treeLevel = 1,
        )
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = womenCategory.token,
            categoryGroup = CategoryGroup.APPAREL,
            isAlcoholCategory = false,
        )
        val apparelCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women|apparel",
            englishDisplayName = "Apparel",
            parentNodeToken = womenCategory.token,
            treeLevel = 2,
        )
        val jeansCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = WOMENS_JEANS_PATH_IDENTIFIER,
            englishDisplayName = JEANS,
            parentNodeToken = apparelCategory.token,
            treeLevel = 3,
        )
        testSetupHelper.serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = listOf(jeansCategory.token),
        )

        fitAttribute = testSetupHelper.createTaxonomyAttribute(FIT)
        aestheticAttribute = testSetupHelper.createTaxonomyAttribute(AESTHETIC)
        unisexFit = testSetupHelper.createTaxonomyAttributeValue(attributeName = FIT, value = "Unisex")
        missyFit = testSetupHelper.createTaxonomyAttributeValue(attributeName = FIT, value = "Missy")
        plusSizeFit = testSetupHelper.createTaxonomyAttributeValue(attributeName = FIT, value = "Plus size")
        bohemianAesthetic = testSetupHelper.createTaxonomyAttributeValue(attributeName = AESTHETIC, value = "Bohemian")
        casualAesthetic = testSetupHelper.createTaxonomyAttributeValue(attributeName = AESTHETIC, value = "Casual")
        outdoorAesthetic = testSetupHelper.createTaxonomyAttributeValue(attributeName = AESTHETIC, value = "Outdoor")

        testSetupHelper.addTaxonomyAttributeFilterableCategory(
            pathIdentifier = WOMENS_JEANS_PATH_IDENTIFIER,
            taxonomyAttributeToken = fitAttribute.token,
            sequence = 1,
        )
        testSetupHelper.addTaxonomyAttributeFilterableCategory(
            pathIdentifier = WOMENS_JEANS_PATH_IDENTIFIER,
            taxonomyAttributeToken = aestheticAttribute.token,
            sequence = 2,
        )

        brand = testSetupHelper.createBrand()
    }

    /**
     * Creates [numProducts] jeans tagged with [taxonomyAttributeValue] and makes the category search
     * return them for that attribute's fit and aesthetic filter keys. Returns their tokens.
     */
    fun buildProducts(
        numProducts: Int,
        taxonomyAttributeValue: TaxonomyAttributeValueEvent,
        taxonomyType: String = JEANS,
        apparelBrand: BrandEvent = brand,
    ): Set<String> {
        val productTokens = List(numProducts) {
            val product = testSetupHelper.createProductForBrand(
                brandToken = apparelBrand.token,
                taxonomyType = taxonomyType,
                categories = listOf(WOMENS_JEANS_PATH_IDENTIFIER),
            )
            testSetupHelper.createProductTaxonomyAttributeValue(
                productToken = product.token,
                brandToken = apparelBrand.token,
                taxonomyAttributeToken = taxonomyAttributeValue.taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValue.token,
                source = ProductAttributeValueSource.BRAND_TAG,
            )
            product.token.id
        }.toSet()

        val filterKeys = listOf(
            filterKeyFactory.withAestheticProductAttributeSlug(taxonomyAttributeValue.slug),
            filterKeyFactory.withFitProductAttributeSlug(taxonomyAttributeValue.slug),
        )
        for (filterKey in filterKeys) {
            searchServiceClient.overrideProducts(
                WOMENS_JEANS_PATH_IDENTIFIER,
                listOf(filterKey.filterKey),
                productTokens.map { it.toToken() },
            )
        }
        return productTokens
    }

    /** Creates a jeans product from [brand] tagged with the given attribute values, keyed by display name. */
    fun buildJeansProductWithAttributes(attributeMap: Map<String, List<String>>): ProductEvent {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = JEANS,
            categories = listOf(WOMENS_JEANS_PATH_IDENTIFIER),
        )
        for ((attributeName, attributeValueNames) in attributeMap) {
            val attribute = when (attributeName) {
                FIT -> fitAttribute
                AESTHETIC -> aestheticAttribute
                else -> throw IllegalArgumentException("Unknown attribute: $attributeName")
            }
            for (attributeValueName in attributeValueNames) {
                val attributeValue = when (attributeValueName) {
                    "Unisex" -> unisexFit
                    "Missy" -> missyFit
                    "Plus size" -> plusSizeFit
                    "Bohemian" -> bohemianAesthetic
                    "Casual" -> casualAesthetic
                    "Outdoor" -> outdoorAesthetic
                    else -> throw IllegalArgumentException("Unknown attribute value: $attributeValueName")
                }
                testSetupHelper.createProductTaxonomyAttributeValue(
                    productToken = product.token,
                    brandToken = brand.token,
                    taxonomyAttributeToken = attribute.token,
                    taxonomyAttributeValueToken = attributeValue.token,
                    source = ProductAttributeValueSource.BRAND_TAG,
                )
            }
        }
        return product
    }

    companion object {
        const val JEANS = "Jeans"
        const val WOMENS_JEANS_PATH_IDENTIFIER = "women|apparel|jeans"
        const val WEB_COMPONENT_NAME = "web$PDP_SHOP_BY_ATTRIBUTES"
        const val IOS_COMPONENT_NAME = "ios$PDP_SHOP_BY_ATTRIBUTES"
        const val MISSY_TITLE = "More missy styles"
        const val BOHEMIAN_TITLE = "More bohemian styles"
        const val SHOP_JEANS_CTA_TEXT = "Shop Jeans"
        const val MISSY_CTA_PATH =
            "/category/Women/subcategory/Apparel/Jeans?filters=product_attribute%3Ata-fit%3Atv-fit-missy"
        const val BOHEMIAN_CTA_PATH =
            "/category/Women/subcategory/Apparel/Jeans?filters=product_attribute%3Ata-aesthetic%3Atv-aesthetic-bohemian"
        const val WEB_ORIGIN = "https://www.faire.com"
    }
}
