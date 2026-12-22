package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INSTRUCTIONS = "Add the name you would like engraved"
private const val RECONCILING_MESSAGE = "Reconciling required customization minimum order quantities"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class RequiredCustomizationMinOrderQuantityBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var customizationFactory: DbCatalogProductCustomization.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        TestInfoAppender.reset()
        TestWarningAppender.reset()
    }

    @Test
    fun `copies the product minimum onto every required customization and leaves the rest alone`() {
        val lowersCustomization = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(500)))
        val raisesCustomization = seedProduct(productMinOrderQuantity = 10, customizations = listOf(required(6), optional(3)))
        val mixed = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(10), required(1), optional(24)))

        runBackfill(dryRun = false)

        assertThat(minimums(lowersCustomization)).isEqualTo(Minimums(product = 5, customizations = listOf(5)))
        assertThat(minimums(raisesCustomization)).isEqualTo(Minimums(product = 10, customizations = listOf(10, 3)))
        assertThat(minimums(mixed)).isEqualTo(Minimums(product = 5, customizations = listOf(5, 5, 24)))
    }

    @Test
    fun `zeroes required customization minimums on open sizing products and leaves the rest alone`() {
        val perStyleOnly = seedProduct(productMinOrderQuantity = 0, customizations = listOf(required(72)), perStyleMinOrderQuantity = 72)
        val perStyleWithProductMinimum = seedProduct(
            productMinOrderQuantity = 5,
            customizations = listOf(required(500), required(0), optional(7)),
            perStyleMinOrderQuantity = 1,
        )
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = false)

        assertThat(minimums(perStyleOnly)).isEqualTo(Minimums(product = 0, customizations = listOf(0), perStyle = 72))
        assertThat(minimums(perStyleWithProductMinimum))
            .isEqualTo(Minimums(product = 5, customizations = listOf(0, 0, 7), perStyle = 1))
        val updatedCustomizationTokens = eventBus.takeEvents<ProductCustomizationEvent>().mapToSet { it.token }
        assertThat(updatedCustomizationTokens)
            .contains(perStyleOnly.customizationTokens[0], perStyleWithProductMinimum.customizationTokens[0])
            .doesNotContain(
                perStyleWithProductMinimum.customizationTokens[1],
                perStyleWithProductMinimum.customizationTokens[2],
            )
    }

    @Test
    fun `reconciles soft deleted products so they are consistent if restored`() {
        val deleted = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(500)))
        brandUserTesterFactory.signUp(brand).deleteProduct(deleted.productToken.id)

        runBackfill(dryRun = false)

        assertThat(minimums(deleted)).isEqualTo(Minimums(product = 5, customizations = listOf(5)))
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `leaves a product alone when its minimum is not a multiple of its case size`() {
        val notMultiple = seedProduct(productMinOrderQuantity = 10, customizations = listOf(required(6)), unitMultiplier = 6)
        val multiple = seedProduct(productMinOrderQuantity = 12, customizations = listOf(required(6)), unitMultiplier = 6)

        runBackfill(dryRun = false)

        assertThat(minimums(notMultiple)).isEqualTo(Minimums(product = 10, customizations = listOf(6)))
        assertThat(minimums(multiple)).isEqualTo(Minimums(product = 12, customizations = listOf(12)))
        assertThat(
            takeLoggedMetadata(
                TestWarningAppender,
                "Skipping product whose minimum order quantity is not a multiple of its case size",
            ),
        ).containsExactly(
            CustomLogDetails.metadata(
                "productToken" to notMultiple.productToken.id,
                "brandToken" to brand.token.id,
                "unitMultiplier" to 6L,
                "productMinOrderQuantity" to 10L,
                "dryRun" to false,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a dry run logs the before and after values and changes nothing`() {
        val product = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(500), optional(2)))
        val before = minimums(product)

        runBackfill(dryRun = true)

        assertThat(minimums(product)).isEqualTo(before)
        assertThat(takeLoggedMetadata(TestInfoAppender, RECONCILING_MESSAGE)).containsExactly(
            CustomLogDetails.metadata(
                "productToken" to product.productToken.id,
                "brandToken" to brand.token.id,
                "productMinOrderQuantity" to 5L,
                "perStyleMinOrderQuantity" to 0L,
                "requiredCustomizationMinOrderQuantitiesBefore" to mapOf(product.customizationTokens[0].id to 500L),
                "requiredCustomizationMinOrderQuantityAfter" to 5L,
                "dryRun" to true,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a second run changes nothing`() {
        val product = seedProduct(productMinOrderQuantity = 10, customizations = listOf(required(6), optional(30)))
        val openSizing = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(5)), perStyleMinOrderQuantity = 1)
        runBackfill(dryRun = false)
        val afterFirstRun = listOf(product, openSizing).map { minimums(it) }
        TestInfoAppender.reset()

        runBackfill(dryRun = false)

        assertThat(afterFirstRun).containsExactly(
            Minimums(product = 10, customizations = listOf(10, 30)),
            Minimums(product = 5, customizations = listOf(0), perStyle = 1),
        )
        assertThat(listOf(product, openSizing).map { minimums(it) }).isEqualTo(afterFirstRun)
        assertThat(takeLoggedMetadata(TestInfoAppender, RECONCILING_MESSAGE)).isEmpty()
    }

    @Test
    fun `a pilot run only touches the listed products`() {
        val listed = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(10)))
        val unlisted = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(10)))

        runBackfill(dryRun = false, productTokens = listOf(listed.productToken))

        assertThat(minimums(listed)).isEqualTo(Minimums(product = 5, customizations = listOf(5)))
        assertThat(minimums(unlisted)).isEqualTo(Minimums(product = 5, customizations = listOf(10)))
    }

    @Test
    fun `publishes product and customization events with the reconciled minimums`() {
        val product = seedProduct(productMinOrderQuantity = 10, customizations = listOf(required(6)))
        val customizationToken = product.customizationTokens.single()
        eventBus.clearEvents<ProductEvent>()
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = false)

        val productEvent = eventBus.takeEvents<ProductEvent>().last { it.token == product.productToken }
        assertThat(productEvent.minOrderQuantity).isEqualTo(10L)
        assertThat(productEvent.customizations.single { it.token == customizationToken }.minOrderQuantity)
            .isEqualTo(10L)
        assertThat(
            eventBus.takeEvents<ProductCustomizationEvent>().last { it.token == customizationToken }.minOrderQuantity,
        ).isEqualTo(Quantity.get(10))
    }

    @Test
    fun `keeps the product and its options for sale`() {
        val product = seedProduct(productMinOrderQuantity = 5, customizations = listOf(required(500)), availableUnits = 10)
        val forSale = Product.State.FOR_SALE to listOf(Product.State.FOR_SALE)
        assertThat(saleStates(product)).isEqualTo(forSale)

        runBackfill(dryRun = false)

        assertThat(minimums(product)).isEqualTo(Minimums(product = 5, customizations = listOf(5)))
        assertThat(saleStates(product)).isEqualTo(forSale)
    }

    private fun runBackfill(dryRun: Boolean, productTokens: List<Token<PRODUCT>> = listOf()) {
        backfila.runBackfill<RequiredCustomizationMinOrderQuantityBackfill, _>(
            params = RequiredCustomizationMinOrderQuantityBackfill.Parameters(
                brandTokens = brand.token.id,
                productTokens = productTokens.joinToString(",") { it.id },
            ),
            dryRun = dryRun,
        )
    }

    private fun seedProduct(
        productMinOrderQuantity: Long,
        customizations: List<CustomizationSeed>,
        perStyleMinOrderQuantity: Long = 0,
        unitMultiplier: Long = 1,
        availableUnits: Long = 1_000,
    ): SeededProduct {
        val productToken = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setAvailableUnits(availableUnits)
            .build(brand)
            .token!!
            .toToken<PRODUCT>()
        val customizationTokens = transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val tokens = customizations.map { seed ->
                val dbCustomization = customizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        active = true,
                        instructions = INSTRUCTIONS,
                        required = seed.required,
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                dbCustomization.minOrderQuantity = Quantity.get(seed.minOrderQuantity)
                session.update(dbCustomization)
                dbCustomization.token
            }
            dbProduct.orderability.minOrderQuantity = Quantity.get(productMinOrderQuantity)
            dbProduct.orderability.perStyleMinOrderQuantity = Quantity.get(perStyleMinOrderQuantity)
            dbProduct.orderability.unitMultiplier = unitMultiplier
            session.update(dbProduct)
            tokens
        }
        return SeededProduct(productToken = productToken, customizationTokens = customizationTokens)
    }

    private fun minimums(product: SeededProduct): Minimums = transactor.callPrimaryReadOnly { session ->
        val dbProduct = ProductQueries.findByToken(session, product.productToken)
        Minimums(
            product = dbProduct.orderability.minOrderQuantity.quantity,
            perStyle = dbProduct.orderability.perStyleMinOrderQuantity.quantity,
            customizations = product.customizationTokens.map {
                ProductCustomizationQueries.findByToken(session, it).minOrderQuantity.quantity
            },
        )
    }

    private fun saleStates(product: SeededProduct): Pair<Product.State, List<Product.State>> =
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.productToken)
            dbProduct.states.state to dbProduct.getNonDeletedOptions().map { it.states.state }
        }

    private fun takeLoggedMetadata(appender: TestAppender, message: String): List<Map<String, Any>> =
        appender.takeLastEntriesContaining { it.message == message }.map { entry ->
            entry.metadata.filterKeys { it.startsWith(LogMetadataKeys.CUSTOM_LOG_DETAILS_PREFIX) }
        }

    private fun required(minOrderQuantity: Long): CustomizationSeed =
        CustomizationSeed(required = true, minOrderQuantity = minOrderQuantity)

    private fun optional(minOrderQuantity: Long): CustomizationSeed =
        CustomizationSeed(required = false, minOrderQuantity = minOrderQuantity)

    private data class CustomizationSeed(
        val required: Boolean,
        val minOrderQuantity: Long,
    )

    private data class SeededProduct(
        val productToken: Token<PRODUCT>,
        val customizationTokens: List<Token<PRODUCT_CUSTOMIZATION>>,
    )

    private data class Minimums(
        val product: Long,
        val customizations: List<Long>,
        val perStyle: Long = 0,
    )

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUpClass() {
            Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        }
    }
}
