package com.faire.catalogs.prepack
import com.faire.address.GeoConstraints
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.product.getOption
import com.faire.product.getOptionByName
import com.faire.product.updateSpecificOption
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandPrePacksPricingTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    private lateinit var thumbnailImage: Image

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        brand = testScenario.brand
        thumbnailImage = brandUser.uploadImage()
    }

    private fun createPrepack(
        product: Product,
        optionNames: List<String>,
        packRatio: List<Long>,
        name: String? = null,
        state: ProductCollection.State,
    ): ProductCollection {
        return brandUser.createOrUpdatePrepack(
            ProductCollection(
                name = name,
                brandToken = brand.token.id,
                state = state,
                type = ProductCollection.Type.PREPACK,
                items = optionNames.mapIndexed { idx, optionName ->
                    val option = product.getOptionByName(optionName)
                    ProductCollectionItem(
                        productOptionToken = option.token,
                        quantity = packRatio[idx],
                        productToken = product.token,
                    )
                },
            ),
        )
    }

    private fun updatePartialOptionsPrices(product: Product, brandUser: BrandUserTester) {
        val priceForCDN = ProductOption.Price(
            geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
            wholesalePrice = moneyOf(20_00L, CurrencyUnit.CAD.code),
            retailPrice = moneyOf(40_00L, CurrencyUnit.CAD.code),
        )
        brandUser.updateProduct(
            product
                .updateSpecificOption(product.getOption("S")) {
                    copy(prices = this.prices + priceForCDN)
                }
                .updateSpecificOption(product.getOption("XL")) {
                    copy(prices = this.prices + priceForCDN)
                },
        )
    }

    @Test
    fun `prepack cannot be created with some options' CAD price missing`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L", "XL")
            .setPricesByWholesale(25_00L)
            .build(brand)

        updatePartialOptionsPrices(product, brandUser)

        val prePack = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Prepack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())
            .second

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(prePack)
        }.isBadRequest()
            .hasMessageContaining("Prepacks' product options must contain the same number of prices")
            .hasMessageNotContaining("{0}")
    }

    @Test
    fun `prepack product cannot be updated with some options' CAD price missing`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L", "XL")
            .setPricesByWholesale(25_00L)
            .build(brand)

        val prePack = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName("Prepack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())
            .second
        brandUser.createOrUpdatePrepack(prePack)

        assertThatThrownBy {
            updatePartialOptionsPrices(product, brandUser)
        }.isServiceException(PrepackProductCollectionValidationException.Type.CONTAINS_DIFFERENT_PRICES)
    }

    @Test
    fun `should be able to create prepack if some options contain USA product option prices`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)

        val smallOption = product.options.first { it.name == "S" }
        val updatedSmallOption = smallOption.copy(
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    wholesalePrice = smallOption.findPrice(ISO3166Alpha3.USA)!!.wholesalePrice,
                    retailPrice = smallOption.findPrice(ISO3166Alpha3.USA)!!.retailPrice,
                ),
            ),
        )

        // Replace the smallOption with updatedSmallOption so one of our options has an entry in option.prices.
        val updatedProduct = brandUser.updateProduct(
            product.copy(
                options = listOf(updatedSmallOption) + product.options.filter { it.token != smallOption.token },
            ),
        ).product!!

        assertThatCode {
            createPrepack(
                product = updatedProduct,
                optionNames = listOf("S", "M", "L"),
                packRatio = listOf(1L, 2L, 1L),
                name = "Pack A",
                state = PUBLISHED,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `create prepack for draft product with null prices is in draft state with 0 price`() {
        // Create a draft product with initial prices
        val draftProduct = productBuilderProvider.get()
            .setName("Draft Product")
            .addVariations("Size", "S", "M", "L")
            .setPricesByWholesale(25_00L)
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .getDraftProduct(brand.token.id)

        // Clear the prices and update the product via brandUser
        val productWithoutPrices = draftProduct.copy(
            options = draftProduct.options.map { option ->
                option.copy(prices = listOf())
            },
        )

        // we need the prices to be null, which can only be done via rpc since [brandUser.createProduct] goes through
        // [BrandProductWriteService] which will default the prices

        val updatedProduct = catalogsCRUDApiHelper.createProduct(
            request = CreateProductRequest(
                product = productWithoutPrices.toBrandProductUpdate(),
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.BRAND,
                    createdByUserToken = brandUser.basicUser.token,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                ),
            ),
        ).product!!

        val collection = ProductCollection(
            name = "Draft Prepack",
            brandToken = brand.token.id,
            state = DRAFT, // Should be in draft state since product has no prices
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(
                    productOptionToken = updatedProduct.getOptionByName("S").token,
                    productToken = updatedProduct.token,
                    brandToken = brand.token.id,
                    quantity = 1L,
                ),
                ProductCollectionItem(
                    productOptionToken = updatedProduct.getOptionByName("M").token,
                    productToken = updatedProduct.token,
                    brandToken = brand.token.id,
                    quantity = 2L,
                ),
                ProductCollectionItem(
                    productOptionToken = updatedProduct.getOptionByName("L").token,
                    productToken = updatedProduct.token,
                    brandToken = brand.token.id,
                    quantity = 1L,
                ),
            ),
        )

        val createdCollection = brandUser.createOrUpdatePrepack(collection)

        with(createdCollection) {
            assertThat(token).startsWith("pc_")
            assertThat(name).isEqualTo("Draft Prepack")
            assertThat(state).isEqualTo(DRAFT)
            assertThat(items).hasSize(3)

            // these fields will be null since we don't use them in brand-portal
            // they are populated for retailers in other services via wire filters
            assertThat(wholesalePrice).isNull()
            assertThat(retailPrice).isNull()
        }

        // Verify the product remains in draft state with no prices
        val retrievedProduct = brandUser.getProduct(updatedProduct.token!!)
        assertThat(retrievedProduct.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
        for (option in retrievedProduct.options) {
            assertThat(option.prices).isEmpty()
        }
    }

    @Test
    fun `create and update preorderable prepack`() {
        val prepackName = "Tasseled cardigan Pack A"
        var (product, collection) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName(prepackName)
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        product = brandUser.getProduct(product.token!!)
        assertThat(product.options).hasSize(4)
        with(product.variationMap!!.entries.single()) {
            assertThat(name).isEqualTo("Size")
            assertThat(entryValues.map { it.value_ }).isEqualTo(listOf("S", "M", "L", "XL"))
            assertThat(type).isEqualTo(ProductVariationType.SIZE)
        }

        val prepackDescription = "1–2–2–1; S–XL"
        val createdCollection = brandUser.createOrUpdatePrepack(collection)
        with(createdCollection) {
            assertThat(name).isEqualTo(prepackName)
            assertThat(description).isEqualTo(prepackDescription)
            assertThat(items).hasSize(4)
        }

        // Mixed Orderability
        transactor.callPrimary { session ->
            val dbProductOption = ProductQueries.findByToken(session, product.token!!).getNonDeletedOptions().first()

            assertThat(dbProductOption.orderability.orderabilityType).isEqualTo(IMMEDIATE)
            dbProductOption.orderability.orderabilityType = PREORDER
            session.update(dbProductOption)
        }

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(createdCollection)
        }.isBadRequest("Prepack could not be activated. Prepacks cannot contain options with different orderability")

        val mixedShipWindowProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), PREORDER)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), PREORDER)
            .build(brand)

        val invalidCollection = prePackProductBuilderProvider.get()
            .fromProduct(mixedShipWindowProduct)
            .setSizeVariations(
                mapOf(
                    "S" to 2,
                    "M" to 2,
                ),
            )
            .setPackName("Pack A")
            .buildProtoOnly(brandUser.getBrandToken())
            .second

        // Mixed Ship Dates
        transactor.callPrimary { session ->
            val dbProductOption = ProductQueries.findByToken(session, mixedShipWindowProduct.token!!)
                .getNonDeletedOptions()
                .first()

            assertThat(dbProductOption.orderability.orderabilityType).isEqualTo(PREORDER)
            dbProductOption.orderability.expectedShipDate = clock.currentDateTime().plusMonths(2)
            session.update(dbProductOption)
        }

        assertThatThrownBy {
            brandUser.createOrUpdatePrepack(invalidCollection)
        }.isBadRequest("Prepack could not be activated. Prepacks cannot contain options with different orderability")
    }
}
