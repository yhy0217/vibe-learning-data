package com.faire.catalogs.prepack
import com.faire.address.GeoConstraints
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.getBrandProductResponse
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.getOptionByName
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.CAD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductPrepackValidationOnUpdateTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `prepack-relevant option orderability update validates published prepacks`() {
        val product = createPrepackProduct()
        createPrepack(product)

        val updatedOption = BrandProductOptionUpdate(
            token = product.getOptionByName("S").token,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 0,
            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                .add(BrandProductOptionUpdate::orderabilityType)
                .add(BrandProductOptionUpdate::expectedShipDate)
                .add(BrandProductOptionUpdate::expectedShipWindowDays)
                .build(),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productUpdate(product, updatedOption))
        }.isServiceException(PrepackProductCollectionValidationException.Type.MIXED_PREPACK)
    }

    @Test
    fun `prepack-relevant option price update validates published prepacks`() {
        val product = createPrepackProduct()
        createPrepack(product)

        val cadPrice = ProductOption.Price(
            geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
            wholesalePrice = moneyOf(20_00L, CAD),
            retailPrice = moneyOf(40_00L, CAD),
        )
        val smallOption = product.getOptionByName("S")
        val updatedOption = BrandProductOptionUpdate(
            token = smallOption.token,
            prices = smallOption.prices + cadPrice,
            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                .add(BrandProductOptionUpdate::prices)
                .build(),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productUpdate(product, updatedOption))
        }.isServiceException(PrepackProductCollectionValidationException.Type.CONTAINS_DIFFERENT_PRICES)
    }

    @Test
    fun `published prepack cannot be created from soft-deleted options`() {
        val product = createPrepackProduct()
        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.getOptionByName("S").copy(lifecycleState = Product.LifecycleState.SOFT_DELETED),
                    product.getOptionByName("M").copy(lifecycleState = Product.LifecycleState.SOFT_DELETED),
                    product.getOptionByName("L"),
                ),
            ),
        )

        assertThatThrownBy { createPrepack(product) }
            .isBadRequest("Prepack could not be activated. Prepacks cannot contain unpublished options")
    }

    @Test
    fun `product update retires a published prepack when its live options are deleted`() {
        val product = createPrepackProduct()
        val prepack = createPrepack(product)

        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.getOptionByName("S").copy(lifecycleState = Product.LifecycleState.SOFT_DELETED),
                    product.getOptionByName("M").copy(lifecycleState = Product.LifecycleState.SOFT_DELETED),
                    product.getOptionByName("L"),
                ),
            ),
        )
        val prepackState = transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.findByToken(session, prepack.token!!.toToken()).state
        }

        assertThat(prepackState).isEqualTo(ProductCollection.State.DELETED)
    }

    @Test
    fun `draft prepack cannot be updated with soft-deleted options`() {
        val product = createPrepackProduct()
        val draftPrepack = createPrepack(product, state = ProductCollection.State.DRAFT)
        softDeletePrepackOptions(product)

        assertThatThrownBy { brandUser.createOrUpdatePrepack(draftPrepack) }
            .isBadRequest("Prepack could not be activated. Prepacks cannot contain unpublished options")
    }

    @ParameterizedTest
    @EnumSource(ProductCollection.State::class, names = ["ARCHIVED", "DELETED"])
    fun `prepack with only soft-deleted options can be retired`(targetState: ProductCollection.State) {
        val product = createPrepackProduct()
        val prepack = createPrepack(product)
        softDeletePrepackOptions(product)

        val retiredPrepack = brandUser.createOrUpdatePrepack(prepack.copy(state = targetState))

        with(retiredPrepack) {
            assertThat(state).isEqualTo(targetState)
            assertThat(items).isEmpty()
        }
        val optionStates = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByTokens(session, prepack.items.map { it.productOptionToken!!.toToken() })
                .map { it.states.lifecycleState }
        }
        assertThat(optionStates).containsExactlyInAnyOrder(
            Product.LifecycleState.SOFT_DELETED,
            Product.LifecycleState.SOFT_DELETED,
        )
    }

    @Test
    fun `removed option can be added back to a published prepack`() {
        val product = createPrepackProduct()
        val prepack = createPrepack(product)
        val removedItem = prepack.items.single { it.productOptionToken == product.getOptionByName("M").token }
        val prepackWithoutMedium = brandUser.createOrUpdatePrepack(
            prepack.copy(items = prepack.items.filterNot { it.token == removedItem.token }),
        )

        val restoredPrepack = brandUser.createOrUpdatePrepack(
            prepackWithoutMedium.copy(items = prepackWithoutMedium.items + removedItem),
        )

        assertThat(restoredPrepack.items.map { it.productOptionToken })
            .containsExactlyInAnyOrderElementsOf(prepack.items.map { it.productOptionToken })
    }

    @Test
    fun `product with a published prepack of only soft-deleted options can be unpublished`() {
        val product = createProductWithOrphanedPrepack()

        val unpublishedProduct = brandUser.updateProduct(
            BrandProductUpdate(
                token = product.token,
                brandToken = product.brandToken,
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::lifecycleState)
                    .build(),
            ),
        ).product!!

        assertThat(unpublishedProduct.lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
    }

    @Test
    fun `editor can load a product with a published prepack of only soft-deleted options`() {
        val product = createProductWithOrphanedPrepack()
        val productToken = product.token!!

        val editorProduct = brandUser.getBrandProductResponse(productToken.toToken()).products.getValue(productToken)

        assertThat(editorProduct.token).isEqualTo(product.token)
    }

    private fun createProductWithOrphanedPrepack(): Product {
        val product = createPrepackProduct()
        createPrepack(product)
        softDeletePrepackOptions(product)
        return product
    }

    private fun softDeletePrepackOptions(product: Product) {
        transactor.callPrimary { session ->
            for (optionName in listOf("S", "M")) {
                val dbOption = ProductOptionQueries.findByToken(
                    session,
                    product.getOptionByName(optionName).token!!.toToken(),
                )
                dbOption.states.lifecycleState = Product.LifecycleState.SOFT_DELETED
                session.update(dbOption)
            }
        }
    }

    private fun createPrepackProduct(): Product {
        return productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .setPricesByWholesale(25_00L)
            .build(brand)
    }

    private fun createPrepack(
        product: Product,
        state: ProductCollection.State = ProductCollection.State.PUBLISHED,
    ): ProductCollection {
        return brandUser.createOrUpdatePrepack(
            ProductCollection(
                name = "Pack A",
                brandToken = brand.token.id,
                state = state,
                type = ProductCollection.Type.PREPACK,
                items = listOf(
                    ProductCollectionItem(
                        productOptionToken = product.getOptionByName("S").token,
                        productToken = product.token,
                        quantity = 1L,
                    ),
                    ProductCollectionItem(
                        productOptionToken = product.getOptionByName("M").token,
                        productToken = product.token,
                        quantity = 1L,
                    ),
                ),
            ),
        )
    }

    private fun productUpdate(
        product: Product,
        updatedOption: BrandProductOptionUpdate,
    ): BrandProductUpdate {
        return BrandProductUpdate(
            token = product.token,
            brandToken = product.brandToken,
            options = listOf(updatedOption),
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::options)
                .build(),
        )
    }
}
