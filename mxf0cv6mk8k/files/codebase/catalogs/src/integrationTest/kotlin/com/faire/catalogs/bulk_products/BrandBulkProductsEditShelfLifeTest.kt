package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHELF_LIFE_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.UserRole
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COFFEE_BEANS = "Coffee Beans"
private const val HOUSE_BLEND = "House Blend"
private const val SAVED_SHELF_LIFE = "Up to 2 weeks"
private const val EDITED_SHELF_LIFE = "1 month"
private const val HOUSE_BLEND_IMAGE = "house-blend.jpg"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BrandBulkProductsEditShelfLifeTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandUser: BrandUserTester
    private lateinit var shelfLifeAttribute: TaxonomyAttribute

    @BeforeEach
    fun setUp() {
        val coffeeBeansType = defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(COFFEE_BEANS)
        val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        val (attribute, values) = adminUser.createTaxonomyAttributeValues(
            attributeName = "Shelf life",
            attributeValues = listOf(SAVED_SHELF_LIFE, EDITED_SHELF_LIFE),
            maxNumberOfValues = 1,
        )
        shelfLifeAttribute = attribute
        for (value in values) {
            serviceEventFixture.createTaxonomyTypeAttributeValue(
                version = 1L,
                taxonomyTypeToken = coffeeBeansType.token!!.toToken(),
                taxonomyAttributeToken = attribute.token!!.toToken(),
                taxonomyAttributeValueToken = value.token!!.toToken(),
                deleted = false,
            )
        }
        settingsMutator.writeSingleValue(
            setting = ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2,
            value = mapOf(SHELF_LIFE_V2.value to attribute.token!!.toToken()),
        )

        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `shelf life edited in an exported sheet is saved on re-upload`() {
        val row = exportRows(seedHouseBlend()).single()
        assertThat(row).containsKey(SHELF_LIFE_V2)

        val result = submit(listOf(row + (SHELF_LIFE_V2 to EDITED_SHELF_LIFE)))

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(savedShelfLife(result.product(HOUSE_BLEND))).containsExactly(EDITED_SHELF_LIFE)
    }

    @Test
    @RunJobs
    fun `blank shelf life cell on re-upload keeps the saved value`() {
        val houseBlend = seedHouseBlend()
        submit(listOf(exportRows(houseBlend).single() + (SHELF_LIFE_V2 to SAVED_SHELF_LIFE)))
            .assertOverview(productsUpdatedCount = 1L)
        val row = exportRows(houseBlend).single()
        assertThat(row[SHELF_LIFE_V2]).isEqualTo(SAVED_SHELF_LIFE)

        val result = submit(listOf(row + (SHELF_LIFE_V2 to "")))

        assertThat(result.englishMessagesByProductName()).isEmpty()
        assertThat(savedShelfLife(result.product(HOUSE_BLEND))).containsExactly(SAVED_SHELF_LIFE)
    }

    private fun seedHouseBlend(): Product {
        return submit(rows = listOf(houseBlendFields()), imageNames = listOf(HOUSE_BLEND_IMAGE))
            .assertOverview(productsDraftCreatedCount = 1L)
            .product(HOUSE_BLEND)
    }

    private fun houseBlendFields(): Map<ProductColumnIdentifier, Any> {
        return mapOf(
            PRODUCT_NAME_ENGLISH to HOUSE_BLEND,
            STATUS_V2 to "Draft",
            PRODUCT_TYPE to COFFEE_BEANS,
            PRODUCT_DESCRIPTION_ENGLISH to "Medium roast whole beans",
            CASE_QUANTITY to 1,
            MINIMUM_ORDER_QUANTITY to 1,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            USD_PRICE_WHOLESALE to 20,
            USD_PRICE_RETAIL to 40,
            PRODUCT_IMAGES to HOUSE_BLEND_IMAGE,
        )
    }

    private fun exportRows(product: Product): List<Map<ProductColumnIdentifier, String>> {
        return testBulkProductSheetCreator.exportProductRows(brandUser, listOf(product.token!!))
    }

    private fun submit(
        rows: List<Map<ProductColumnIdentifier, Any>>,
        imageNames: List<String> = listOf(),
    ): ImportRunResult = bulkImportRunResults.submit(brandUser, rows, imageNames)

    private fun savedShelfLife(product: Product): List<String?> = product.attributeValues
        .filter { it.attribute?.token == shelfLifeAttribute.token }
        .flatMap { attributeValues -> attributeValues.values.map { it.value_ } }
}
