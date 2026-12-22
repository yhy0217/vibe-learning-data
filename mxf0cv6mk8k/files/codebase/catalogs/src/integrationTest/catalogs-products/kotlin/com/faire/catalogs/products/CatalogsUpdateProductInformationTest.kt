package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation.Companion.MAX_CONTENT_LENGTH
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.taxonomy.createTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.product.ApparelAttributes
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.data.Product
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductInformation.FieldName.BEAUTY_AND_WELLNESS_INGREDIENTS
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.settings.ReturnOrderSetting
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyCoreSettings.FOOD_AND_BEVERAGE_PATH_IDENTIFIERS
import com.faire.taxonomy.TaxonomyCoreSettings.PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsUpdateProductInformationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var hatTaxonomyType: TaxonomyType
    private lateinit var shirtTaxonomyType: TaxonomyType
    private lateinit var seasonAttribute: TaxonomyAttribute
    private lateinit var seasonAttributeValues: List<TaxonomyAttributeValue>
    private lateinit var careAttribute: TaxonomyAttribute
    private lateinit var careAttributeValues: List<TaxonomyAttributeValue>
    private lateinit var taxonomyAdmin: AdminUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            ReturnOrderSetting.BETTER_PRODUCT_INFORMATION_APPAREL_PATH_IDENTIFIERS,
            listOf("men|apparel"),
        )

        taxonomyAdmin = adminUserTesterFactory.create()
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)

        hatTaxonomyType = taxonomyAdmin.createTaxonomyType("Men's Hats")
        shirtTaxonomyType = taxonomyAdmin.createTaxonomyType("Men's Shirts")
        val seasonAttributeInfo = taxonomyAdmin.createTaxonomyAttributeValues(
            ApparelAttributes.SEASON,
            ApparelAttributes.SEASON_ENTRIES,
            attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            displayOnProductPage = true,
            displayAsPill = false,
            maxNumberOfValues = 1L,
        )
        seasonAttribute = seasonAttributeInfo.first
        seasonAttributeValues = seasonAttributeInfo.second

        val careAttributeInfo = taxonomyAdmin.createTaxonomyAttributeValues(
            ApparelAttributes.CARE_INSTRUCTIONS,
            ApparelAttributes.CARE_INSTRUCTIONS_ENTRIES,
            attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            displayOnProductPage = true,
            displayAsPill = false,
            isFilterable = false,
            maxNumberOfValues = 1L,
        )
        careAttribute = careAttributeInfo.first
        careAttributeValues = careAttributeInfo.second

        val menTreeNodeToken = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Men",
            parentNodeToken = null,
            position = 1,
            pathIdentifier = "men",
            treeLevel = 1,
        ).token
        val accessoriesTreeNodeToken = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Accessories",
            parentNodeToken = menTreeNodeToken,
            position = 1,
            pathIdentifier = "men|accessories",
            treeLevel = 2,
        ).token
        val hatTreeNodeToken = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Hats",
            parentNodeToken = accessoriesTreeNodeToken,
            position = 1,
            pathIdentifier = "men|accessories|hats",
            treeLevel = 3,
        ).token
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = hatTaxonomyType.token!!.toToken(),
            treeNodeTokens = listOf(menTreeNodeToken, accessoriesTreeNodeToken, hatTreeNodeToken),
        )
        val apparelTreeNodeToken = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Apparel",
            parentNodeToken = menTreeNodeToken,
            position = 2,
            pathIdentifier = "men|apparel",
            treeLevel = 2,
        ).token
        val shirtTreeNodeToken = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Shirts",
            parentNodeToken = apparelTreeNodeToken,
            position = 1,
            pathIdentifier = "men|apparel|shirts",
            treeLevel = 3,
        ).token
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = shirtTaxonomyType.token!!.toToken(),
            treeNodeTokens = listOf(menTreeNodeToken, apparelTreeNodeToken, shirtTreeNodeToken),
        )
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `create product with productInformation`() {
        val product = productBuilderProvider.get()
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = APPAREL_FABRIC_CONTENT,
                        fieldContent = "100% silk",
                    ),
                ),
            )
            .getDraftProduct(brand.token.id)

        val createdProduct = brandUser.createProduct(product).product!!

        with(createdProduct.productInformation.single()) {
            assertThat(fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
            assertThat(fieldContent).isEqualTo("100% silk")
        }

        brandUser.setLocale(LocaleKey.FRENCH)
        with(brandUser.getProduct(createdProduct.token!!).productInformation.single()) {
            assertThat(fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
            assertThat(fieldContent).isEqualTo("fr:100% silk")
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `create product with food and beverage productInformation`() {
        settingsMutator.writeSingleValue(
            FOOD_AND_BEVERAGE_PATH_IDENTIFIERS,
            listOf("men|accessories|hats"),
        )

        val hotChocolateMix = productBuilderProvider.get()
            .setTaxonomyType("Men's Hats")
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
                        fieldContent = "cane sugar, maltodextrin, cocoa, natural flavours, sea salt, guar gum.",
                    ),
                ),
            )
            .getDraftProduct(brand.token.id)

        val createdHotChocolateMix = brandUser.createProduct(hotChocolateMix).product!!

        with(createdHotChocolateMix.productInformation.single()) {
            assertThat(fieldName).isEqualTo(FOOD_AND_BEVERAGE_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("cane sugar, maltodextrin, cocoa, natural flavours, sea salt, guar gum.")
        }

        brandUser.setLocale(LocaleKey.FRENCH)
        with(brandUser.getProduct(createdHotChocolateMix.token!!).productInformation.single()) {
            assertThat(fieldName).isEqualTo(FOOD_AND_BEVERAGE_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("fr:cane sugar, maltodextrin, cocoa, natural flavours, sea salt, guar gum.")
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `create product with beauty and wellness productInformation`() {
        settingsMutator.writeSingleValue(
            PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )

        val handCreamSanitizer = productBuilderProvider.get()
            .setTaxonomyType("Men's Shirts")
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
                        fieldContent = "Mandarin Rind, Rosemary Leaf, Cedar Atlas",
                    ),
                ),
            )
            .getDraftProduct(brand.token.id)

        val createdHandCreamSanitizer = brandUser.createProduct(handCreamSanitizer).product!!

        with(createdHandCreamSanitizer.productInformation.single()) {
            assertThat(fieldName).isEqualTo(BEAUTY_AND_WELLNESS_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("Mandarin Rind, Rosemary Leaf, Cedar Atlas")
        }

        brandUser.setLocale(LocaleKey.FRENCH)
        with(brandUser.getProduct(createdHandCreamSanitizer.token!!).productInformation.single()) {
            assertThat(fieldName).isEqualTo(BEAUTY_AND_WELLNESS_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("fr:Mandarin Rind, Rosemary Leaf, Cedar Atlas")
        }
    }

    @Test
    @RunJobs
    fun `update product with only F&B ingredients`() {
        settingsMutator.writeSingleValue(
            FOOD_AND_BEVERAGE_PATH_IDENTIFIERS,
            listOf("men|accessories|hats"),
        )

        val hotChocolateMix = productBuilderProvider.get()
            .setTaxonomyType("Men's Hats")
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
                        fieldContent = "cane sugar, maltodextrin, cocoa, natural flavours, sea salt, guar gum.",
                    ),
                ),
            )
            .build(brand)

        with(hotChocolateMix.productInformation.single()) {
            assertThat(fieldName).isEqualTo(FOOD_AND_BEVERAGE_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("cane sugar, maltodextrin, cocoa, natural flavours, sea salt, guar gum.")
        }

        val updatedHotChocolateMix = updateProductInfo(
            product = hotChocolateMix,
            fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
            fieldContent = "cane sugar, maltodextrin, cocoa",
        )!!

        with(updatedHotChocolateMix.productInformation.single()) {
            assertThat(fieldName).isEqualTo(FOOD_AND_BEVERAGE_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("cane sugar, maltodextrin, cocoa")
        }
    }

    @Test
    @RunJobs
    fun `update product with only beauty ingredients`() {
        settingsMutator.writeSingleValue(
            PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )

        val handCreamSanitizer = productBuilderProvider.get()
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
                        fieldContent = "Mandarin Rind, Rosemary Leaf, Cedar Atlas",
                    ),
                ),
            )
            .setTaxonomyType("Men's Shirts")
            .build(brand)

        with(handCreamSanitizer.productInformation.single()) {
            assertThat(fieldName).isEqualTo(BEAUTY_AND_WELLNESS_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("Mandarin Rind, Rosemary Leaf, Cedar Atlas")
        }

        val updatedHandCreamSanitizer = updateProductInfo(
            product = handCreamSanitizer,
            fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
            fieldContent = "Mandarin Rind",
        )!!

        with(updatedHandCreamSanitizer.productInformation.single()) {
            assertThat(fieldName).isEqualTo(BEAUTY_AND_WELLNESS_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("Mandarin Rind")
        }
    }

    @Test
    fun `update beauty and wellness ingredients also updates food and beverage ingredients`() {
        settingsMutator.writeSingleValue(
            PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )
        settingsMutator.writeSingleValue(
            FOOD_AND_BEVERAGE_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )

        val mensShirt = productBuilderProvider.get()
            .setTaxonomyType("Men's Shirts")
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
                        fieldContent = "Mandarin Rind, Rosemary Leaf, Cedar Atlas",
                    ),
                ),
            )
            .build(brand)

        with(mensShirt.productInformation.single()) {
            assertThat(fieldName).isEqualTo(BEAUTY_AND_WELLNESS_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("Mandarin Rind, Rosemary Leaf, Cedar Atlas")
        }

        val updateHandCreamSanitizerFBIngredient = updateProductInfo(
            product = mensShirt,
            fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
            fieldContent = "Mandarin Rind",
        )!!

        with(updateHandCreamSanitizerFBIngredient.productInformation) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.fieldName }).containsExactlyInAnyOrder(
                BEAUTY_AND_WELLNESS_INGREDIENTS,
                FOOD_AND_BEVERAGE_INGREDIENTS,
            )
            assertThat(this).allMatch { it.fieldContent == "Mandarin Rind" }
        }

        val updateMensShirtWithFBIngredient = updateProductInfo(
            product = mensShirt,
            fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
            fieldContent = "Cedar Atlas",
        )!!

        with(updateMensShirtWithFBIngredient.productInformation) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.fieldName }).containsExactlyInAnyOrder(
                BEAUTY_AND_WELLNESS_INGREDIENTS,
                FOOD_AND_BEVERAGE_INGREDIENTS,
            )
            assertThat(this).allMatch { it.fieldContent == "Cedar Atlas" }
        }
    }

    @Test
    fun `update food and beverage ingredients fields also updates beauty and wellness ingredients`() {
        settingsMutator.writeSingleValue(
            PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )
        settingsMutator.writeSingleValue(
            FOOD_AND_BEVERAGE_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )

        val mensShirt = productBuilderProvider.get()
            .setTaxonomyType("Men's Shirts")
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
                        fieldContent = "cane sugar, maltodextrin, cocoa, natural flavours, sea salt, guar gum.",
                    ),
                ),
            )
            .build(brand)

        with(mensShirt.productInformation.single()) {
            assertThat(fieldName).isEqualTo(FOOD_AND_BEVERAGE_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("cane sugar, maltodextrin, cocoa, natural flavours, sea salt, guar gum.")
        }

        val updateHotChocolateMixWithBeautyIngredient = updateProductInfo(
            product = mensShirt,
            fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
            fieldContent = "cane sugar, maltodextrin, cocoa",
        )!!

        with(updateHotChocolateMixWithBeautyIngredient.productInformation) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.fieldName }).containsExactlyInAnyOrder(
                BEAUTY_AND_WELLNESS_INGREDIENTS,
                FOOD_AND_BEVERAGE_INGREDIENTS,
            )
            assertThat(this).allMatch { it.fieldContent == "cane sugar, maltodextrin, cocoa" }
        }

        val updateMensShirtWithFBIngredient = updateProductInfo(
            product = mensShirt,
            fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
            fieldContent = "sea salt",
        )!!

        with(updateMensShirtWithFBIngredient.productInformation) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.fieldName }).containsExactlyInAnyOrder(
                BEAUTY_AND_WELLNESS_INGREDIENTS,
                FOOD_AND_BEVERAGE_INGREDIENTS,
            )
            assertThat(this).allMatch { it.fieldContent == "sea salt" }
        }
    }

    @Test
    fun `product information can be added after product creation`() {
        settingsMutator.writeSingleValue(
            PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )
        settingsMutator.writeSingleValue(
            FOOD_AND_BEVERAGE_PATH_IDENTIFIERS,
            listOf("men|apparel|shirts"),
        )

        val mensShirt = productBuilderProvider.get()
            .setTaxonomyType("Men's Shirts")
            .build(brand)

        assertThat(mensShirt.productInformation).isEmpty()

        val updateMensShirtWithBeautyIngredient = updateProductInfo(
            product = mensShirt,
            fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
            fieldContent = "cane sugar, maltodextrin, cocoa",
        )!!

        with(updateMensShirtWithBeautyIngredient.productInformation) {
            assertThat(this).hasSize(1)
            assertThat(this.single { it.fieldName == BEAUTY_AND_WELLNESS_INGREDIENTS }.fieldContent)
                .isEqualTo("cane sugar, maltodextrin, cocoa")
        }

        val updateMensShirtWithFBIngredient = updateProductInfo(
            product = mensShirt,
            fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
            fieldContent = "sea salt",
        )!!

        with(updateMensShirtWithFBIngredient.productInformation) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.fieldName }).containsExactlyInAnyOrder(
                BEAUTY_AND_WELLNESS_INGREDIENTS,
                FOOD_AND_BEVERAGE_INGREDIENTS,
            )
            assertThat(this).allMatch { it.fieldContent == "sea salt" }
        }
    }

    @Test
    @RunJobs
    fun `productInformation can hold a string of 2000 characters and no more`() {
        settingsMutator.writeSingleValue(
            FOOD_AND_BEVERAGE_PATH_IDENTIFIERS,
            listOf("men|accessories|hats"),
        )

        val hotChocolateMix = productBuilderProvider.get()
            .setTaxonomyType("Men's Hats")
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
                        fieldContent = "b".repeat(2000),
                    ),
                ),
            )
            .getDraftProduct(brand.token.id)

        val createdHotChocolateMix = brandUser.createProduct(hotChocolateMix).product!!

        with(createdHotChocolateMix.productInformation.single()) {
            assertThat(fieldName).isEqualTo(FOOD_AND_BEVERAGE_INGREDIENTS)
            assertThat(fieldContent).isEqualTo("b".repeat(2000))
        }
        val juiceMix = productBuilderProvider.get()
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = FOOD_AND_BEVERAGE_INGREDIENTS,
                        fieldContent = "b".repeat(2001),
                    ),
                ),
            )
            .getDraftProduct(brand.token.id)
        assertThatThrownBy { brandUser.createProduct(juiceMix) }
            .hasMessage("Product information cannot be longer than $MAX_CONTENT_LENGTH characters")
    }

    // FWIW, custom products can't currently have product information set in brand portal
    @Test
    fun `create custom product with productInformation`() {
        val product = productBuilderProvider.get().setProductInformation(
            listOf(
                ProductInformation(
                    fieldName = APPAREL_FABRIC_CONTENT,
                    fieldContent = "100% silk",
                ),
            ),
        )
            .setMerchandisingType(Product.MerchandisingType.CUSTOM)
            .getDraftProduct(brand.token.id)

        val response = brandUser.createProduct(product).product!!

        with(response.productInformation.single()) {
            assertThat(fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
            assertThat(fieldContent).isEqualTo("100% silk")
        }
    }

    // FWIW, custom products can't currently have product information set in brand portal
    @Test
    fun `create custom product with productInformation using alternative endpoint`() {
        val product = productBuilderProvider.get().setProductInformation(
            listOf(
                ProductInformation(
                    fieldName = APPAREL_FABRIC_CONTENT,
                    fieldContent = "100% silk",
                ),
            ),
        )
            .setMerchandisingType(Product.MerchandisingType.CUSTOM)
            .getDraftProduct(brand.token.id)

        val response = brandUser.createProduct(product).product!!

        with(response.productInformation.single()) {
            assertThat(fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
            assertThat(fieldContent).isEqualTo("100% silk")
        }
    }

    @Test
    fun `update product with productInformation`() {
        val product = productBuilderProvider.get()
            .build(brand)

        val newFabricContent = """
      50% Cotton, 40% Wool and 10% of a lot of other things to make this string very
      very long. Longer then 50 characters actually. Is it long enough now?
        """.trimIndent()

        val updatedRegularProduct = brandUser.updateProduct(
            product.copy(
                productInformation = listOf(
                    ProductInformation(
                        fieldName = APPAREL_FABRIC_CONTENT,
                        fieldContent = newFabricContent,
                    ),
                ),
            ),
        ).product!!

        with(updatedRegularProduct.productInformation.single()) {
            assertThat(fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
            assertThat(fieldContent).isEqualTo(newFabricContent)
        }
    }

    @Test
    fun `getProduct returns product information`() {
        val product = productBuilderProvider.get()
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = APPAREL_FABRIC_CONTENT,
                        fieldContent = "60% linen, 40% cotton",
                    ),
                ),
            )
            .build(brand)

        val createdProduct = brandUser.getProduct(product.token!!)

        with(createdProduct.productInformation.first()) {
            assertThat(fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
            assertThat(fieldContent).isEqualTo("60% linen, 40% cotton")
        }
    }

    @Test
    fun `reject product with beauty ingredients but without taxonomy type`() {
        val product = productBuilderProvider.get()
            .setProductInformation(
                listOf(
                    ProductInformation(
                        fieldName = BEAUTY_AND_WELLNESS_INGREDIENTS,
                        fieldContent = "Mandarin Rind, Rosemary Leaf, Cedar Atlas",
                    ),
                ),
            )
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .getDraftProduct(brand.token.id)
        assertThatThrownBy { brandUser.createProduct(product) }.isBadRequest()
    }

    private fun updateProductInfo(product: Product, fieldName: FieldName, fieldContent: String): Product? {
        return brandUser.updateProduct(
            product.copy(
                productInformation = listOf(
                    ProductInformation(
                        fieldName = fieldName,
                        fieldContent = fieldContent,
                    ),
                ),
            ),
        ).product
    }
}
