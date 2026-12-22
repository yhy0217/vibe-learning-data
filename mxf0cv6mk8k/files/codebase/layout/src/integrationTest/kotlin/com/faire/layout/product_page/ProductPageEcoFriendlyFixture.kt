package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.NavigationTreeTestFixtures
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.OnClickEventNames.ECO_FRIENDLY_PRODUCT_PAGE_CAROUSEL_ON_CLICK_EVENT_SUFFIX
import com.faire.layout.TestSetupHelper
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.NavigationTreeNode.NodeContentType.PRODUCT
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyCoreSettings.ECO_FRIENDLY_ATTRIBUTE_TOKENS_230308
import jakarta.inject.Inject

private const val C1_CATEGORY_IDENTIFIER = "women"
private const val C2_CATEGORY_IDENTIFIER = "women|apparel"
private const val ECO_FRIENDLY_TAXONOMY_TYPE = "ecofriendly"
private const val PLASTIC_TAXONOMY_TYPE = "plastic"
private const val PRODUCT_MATERIALS_ATTRIBUTE = "Product Materials"
private const val PRIMARY_MATERIAL_ATTRIBUTE = "Primary Material"
private const val ORGANIC_VALUE = "Organic"
private const val PLASTIC_VALUE = "Plastic"
private const val NUM_OTHER_ECO_FRIENDLY_PRODUCTS = 5

/**
 * Seeds a `women|apparel` C2 with an eco-friendly sub-category, one eco-friendly product (tagged with an
 * eco-friendly attribute value) plus one non-eco-friendly sibling in the same brand, and
 * [NUM_OTHER_ECO_FRIENDLY_PRODUCTS] eco-friendly products from other brands that the search stub returns
 * for the eco-friendly category — the fixture the product-page "eco-friendly products you may like"
 * carousel needs to render on [Seeded.ecoFriendlyProduct].
 *
 * Used by [ProductPageEcoFriendlyProductRecommenderTest]. Callers set up
 * [com.faire.layout.categories.CategoriesTestScenario] first; it lives in the test target, not this helper.
 */
internal class ProductPageEcoFriendlyFixture @Inject constructor(
    private val testSetupHelper: TestSetupHelper,
    private val settingsMutator: SettingsMutator,
    private val searchServiceClient: TestSearchServiceClient,
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
) {
    data class Seeded(
        val ecoFriendlyProduct: ProductEvent,
        val nonEcoFriendlyProduct: ProductEvent,
        val otherEcoFriendlyBrandProducts: Map<Token<BRAND>, ProductEvent>,
    )

    fun seed(): Seeded {
        val ecoFriendlyTaxonomyType = testSetupHelper.createTaxonomyType(name = ECO_FRIENDLY_TAXONOMY_TYPE)
        val plasticTaxonomyType = testSetupHelper.createTaxonomyType(name = PLASTIC_TAXONOMY_TYPE)

        val womenCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = C1_CATEGORY_IDENTIFIER,
            englishDisplayName = "Women",
            treeLevel = 1,
        )
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = womenCategory.token,
            categoryGroup = CategoryGroup.APPAREL,
            isAlcoholCategory = false,
        )
        val apparelCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = C2_CATEGORY_IDENTIFIER,
            englishDisplayName = "Apparel",
            parentNodeToken = womenCategory.token,
            treeLevel = 2,
        )
        val ecoFriendlyCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "$C2_CATEGORY_IDENTIFIER|$ECO_FRIENDLY_PRODUCTS",
            englishDisplayName = ecoFriendlyTaxonomyType.name,
            parentNodeToken = apparelCategory.token,
            treeLevel = 3,
        )
        val nonEcoFriendlyCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "$C2_CATEGORY_IDENTIFIER|$PLASTIC_TAXONOMY_TYPE",
            englishDisplayName = plasticTaxonomyType.name,
            parentNodeToken = apparelCategory.token,
            treeLevel = 3,
        )
        testSetupHelper.serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = ecoFriendlyTaxonomyType.token,
            treeNodeTokens = listOf(ecoFriendlyCategory.token),
        )
        testSetupHelper.serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = plasticTaxonomyType.token,
            treeNodeTokens = listOf(nonEcoFriendlyCategory.token),
        )

        testSetupHelper.createNavigationTreeNode(
            nodeContentType = PRODUCT,
            pathIdentifier = ecoFriendlyCategory.pathIdentifier,
            displayName = ecoFriendlyCategory.englishDisplayName,
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("test"),
            parentCategoryNodeToken = apparelCategory.token,
        )
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = PRODUCT,
            pathIdentifier = nonEcoFriendlyCategory.pathIdentifier,
            displayName = nonEcoFriendlyCategory.pathIdentifier,
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("test"),
            parentCategoryNodeToken = apparelCategory.token,
        )

        val productMaterialsAttribute = testSetupHelper.createTaxonomyAttribute(
            name = PRODUCT_MATERIALS_ATTRIBUTE,
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )
        val organicMaterialsValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = PRODUCT_MATERIALS_ATTRIBUTE,
            value = ORGANIC_VALUE,
            sequence = 1,
        )
        val primaryMaterialAttribute = testSetupHelper.createTaxonomyAttribute(
            name = PRIMARY_MATERIAL_ATTRIBUTE,
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )
        val plasticMaterialsValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = PRIMARY_MATERIAL_ATTRIBUTE,
            value = PLASTIC_VALUE,
            sequence = 1,
        )
        settingsMutator.writeSingleValue(
            setting = ECO_FRIENDLY_ATTRIBUTE_TOKENS_230308,
            value = listOf(productMaterialsAttribute.token.id),
        )

        val mainBrand = testSetupHelper.createBrand()
        val ecoFriendlyProduct = testSetupHelper.createProductForBrand(
            brandToken = mainBrand.token,
            taxonomyType = ecoFriendlyTaxonomyType.name,
            description = "The Best Product Ever!",
            madeInCountry = Country.CAN,
            categories = listOf(C1_CATEGORY_IDENTIFIER, C2_CATEGORY_IDENTIFIER),
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = ecoFriendlyProduct.token,
            brandToken = mainBrand.token,
            taxonomyAttributeToken = productMaterialsAttribute.token,
            taxonomyAttributeValueToken = organicMaterialsValue.token,
            strValue = ORGANIC_VALUE,
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        val nonEcoFriendlyProduct = testSetupHelper.createProductForBrand(
            brandToken = mainBrand.token,
            taxonomyType = plasticTaxonomyType.name,
            description = "Not an eco-friendly product",
            madeInCountry = Country.CAN,
            categories = listOf(C1_CATEGORY_IDENTIFIER, C2_CATEGORY_IDENTIFIER),
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = nonEcoFriendlyProduct.token,
            brandToken = mainBrand.token,
            taxonomyAttributeToken = primaryMaterialAttribute.token,
            taxonomyAttributeValueToken = plasticMaterialsValue.token,
            strValue = PLASTIC_VALUE,
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        val otherEcoFriendlyBrandProducts = (1..NUM_OTHER_ECO_FRIENDLY_PRODUCTS).associate { i ->
            val ecoBrand = testSetupHelper.createBrand(isZipCodeProtectionEnabled = false)
            val product = testSetupHelper.createProductForBrand(
                brandToken = ecoBrand.token,
                taxonomyType = ecoFriendlyTaxonomyType.name,
                description = "Eco-friendly dress $i",
                madeInCountry = Country.CAN,
                categories = listOf(C1_CATEGORY_IDENTIFIER, C2_CATEGORY_IDENTIFIER),
            )
            testSetupHelper.createProductTaxonomyAttributeValue(
                productToken = product.token,
                brandToken = ecoBrand.token,
                taxonomyAttributeToken = productMaterialsAttribute.token,
                taxonomyAttributeValueToken = organicMaterialsValue.token,
                strValue = ORGANIC_VALUE,
                source = ProductAttributeValueSource.BRAND_TAG,
            )
            ecoBrand.token to product
        }

        val filterKeys = listOf(
            supportedCatNavFilterKeyFactory.withNavigationPath("$C2_CATEGORY_IDENTIFIER|$ECO_FRIENDLY_PRODUCTS"),
        )
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = C2_CATEGORY_IDENTIFIER,
            filterKeys = filterKeys.map { it.filterKey },
            results = listOf(ecoFriendlyProduct.token) + otherEcoFriendlyBrandProducts.values.map { it.token },
        )

        return Seeded(
            ecoFriendlyProduct = ecoFriendlyProduct,
            nonEcoFriendlyProduct = nonEcoFriendlyProduct,
            otherEcoFriendlyBrandProducts = otherEcoFriendlyBrandProducts,
        )
    }

    companion object {
        const val WEB_COMPONENT_NAME = "web$ECO_FRIENDLY_PRODUCT_PAGE_CAROUSEL_ON_CLICK_EVENT_SUFFIX"
        const val IOS_COMPONENT_NAME = "ios$ECO_FRIENDLY_PRODUCT_PAGE_CAROUSEL_ON_CLICK_EVENT_SUFFIX"
        const val CAROUSEL_TITLE = "Eco-friendly products you may like"
        const val ECO_FRIENDLY_CATEGORY_PAGE_URL = "https://www.faire.com/category/Women/subcategory/Apparel/ecofriendly"
    }
}
