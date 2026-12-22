package com.faire.catalogs.products.fulfillment

import com.faire.api.isBadRequest
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentBarcode
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentPreferences
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentBarcodeQueries
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentPreferencesQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior.STOP_SELLING
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_OOS_PREFERENCES_260611
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private object ProductOptionFulfillmentPreferencesServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionFulfillmentPreferencesServiceTest {
    @MiskTestModule
    private val module = ProductOptionFulfillmentPreferencesServiceTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var preferencesService: ProductOptionFulfillmentPreferencesService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var preferencesFactory: DbCatalogProductOptionFulfillmentPreferences.Factory

    @Inject
    private lateinit var barcodesFactory: DbCatalogProductOptionFulfillmentBarcode.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `out of stock behavior defaults to stop selling when never set`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        settingsMutator.writeSingleValue(ENABLE_FBF_OOS_PREFERENCES_260611, true, brand.token.id)
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        preferencesService.updateFulfillmentPreferences(
            brandToken = brand.token,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = optionToken.id,
                    fulfillmentBarcodes = listOf("Barcode_1"),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )

        val preferences = preferencesService.getFulfillmentPreferences(optionToken)!!
        with(preferences) {
            assertThat(fulfillmentBarcodes).containsExactly("Barcode_1")
            assertThat(fulfilledByFaireOutOfStockBehavior).isEqualTo(STOP_SELLING)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductOptionFulfillmentPreferencesQueries.findByOptionTokens(session, listOf(optionToken)).singleOrNull()!!
                    .fulfilledByFaireOutOfStockBehavior,
            ).isEqualTo(STOP_SELLING)
            assertThat(findBarcodes(session, optionToken)).containsExactly("Barcode_1")
        }
    }

    @Test
    fun `replaces fulfillment barcode row instead of adding a second barcode`() {
        val optionToken = createEnrolledOption()

        updateBarcode(optionToken, "Barcode_1")
        updateBarcode(optionToken, "Barcode_2")

        transactor.callPrimaryReadOnly { session ->
            assertThat(findBarcodes(session, optionToken)).containsExactly("Barcode_2")
        }
    }

    @Test
    fun `writing the same fulfillment barcode twice keeps a single row`() {
        val optionToken = createEnrolledOption()

        updateBarcode(optionToken, "Barcode_1")
        updateBarcode(optionToken, "Barcode_1")

        transactor.callPrimaryReadOnly { session ->
            assertThat(findBarcodes(session, optionToken)).containsExactly("Barcode_1")
        }
    }

    @Test
    fun `clears fulfillment barcode by deleting the barcode row`() {
        val optionToken = createEnrolledOption()

        updateBarcode(optionToken, "Barcode_1")
        updateBarcode(optionToken, "")

        transactor.callPrimaryReadOnly { session ->
            assertThat(findBarcodes(session, optionToken)).isEmpty()
        }
    }

    @Test
    fun `getFulfillmentPreferences returns barcodes from the barcodes table`() {
        val optionToken = createEnrolledOption()
        seedPreferencesAndBarcodes(optionToken, listOf("Z_Barcode", "M_Barcode", "A_Barcode"))

        assertThat(preferencesService.getFulfillmentPreferences(optionToken)!!.fulfillmentBarcodes)
            .containsExactlyInAnyOrder("A_Barcode", "M_Barcode", "Z_Barcode")
    }

    @Test
    fun `changing one of several barcodes publishes an event with a higher version and the new list`() {
        val optionToken = createEnrolledOption()
        updateBarcodes(optionToken, listOf("Barcode_A", "Barcode_B"))
        val originalVersion = eventBus.takeEvents<ProductOptionFulfillmentPreferencesEvent>().last().version
        clock.advance(1_000)

        updateBarcodes(optionToken, listOf("Barcode_A", "Barcode_C"))

        val event = eventBus.takeEvents<ProductOptionFulfillmentPreferencesEvent>().single()
        with(event) {
            assertThat(fulfillmentBarcodes).containsExactlyInAnyOrder("Barcode_A", "Barcode_C")
            assertThat(version).isGreaterThan(originalVersion)
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(findBarcodes(session, optionToken)).containsExactlyInAnyOrder("Barcode_A", "Barcode_C")
        }
    }

    @Test
    fun `adding a barcode publishes an event with a higher version and the new list`() {
        val optionToken = createEnrolledOption()
        updateBarcodes(optionToken, listOf("Barcode_A"))
        val originalVersion = eventBus.takeEvents<ProductOptionFulfillmentPreferencesEvent>().last().version
        clock.advance(1_000)

        updateBarcodes(optionToken, listOf("Barcode_A", "Barcode_B"))

        val event = eventBus.takeEvents<ProductOptionFulfillmentPreferencesEvent>().single()
        with(event) {
            assertThat(fulfillmentBarcodes).containsExactlyInAnyOrder("Barcode_A", "Barcode_B")
            assertThat(version).isGreaterThan(originalVersion)
        }
    }
    @Test
    fun `re-saving the same barcodes in a different order keeps the existing rows`() {
        val optionToken = createEnrolledOption()
        updateBarcodes(optionToken, listOf("Barcode_A", "Barcode_B", "Barcode_C"))
        val originalRowIds = findBarcodeRowIds(optionToken)

        updateBarcodes(optionToken, listOf("Barcode_C", "Barcode_B", "Barcode_A"))

        assertThat(findBarcodeRowIds(optionToken)).containsExactlyInAnyOrderElementsOf(originalRowIds)
    }

    @Test
    fun `writes and returns multiple fulfillment barcodes from the list field`() {
        val optionToken = createEnrolledOption()

        preferencesService.updateFulfillmentPreferences(
            brandToken = brandTokenFor(optionToken),
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = optionToken.id,
                    fulfillmentBarcodes = listOf("List_A", "List_B"),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )

        assertThat(preferencesService.getFulfillmentPreferences(optionToken)!!.fulfillmentBarcodes)
            .containsExactlyInAnyOrder("List_A", "List_B")
        transactor.callPrimaryReadOnly { session ->
            assertThat(findBarcodes(session, optionToken)).containsExactlyInAnyOrder("List_A", "List_B")
        }
    }

    @Test
    fun `rejects a barcode that exists on another option's barcodes table`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        settingsMutator.writeSingleValue(ENABLE_FBF_OOS_PREFERENCES_260611, true, brand.token.id)
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val option1Token = product.options[0].token!!.toToken<PRODUCT_OPTION>()
        val option2Token = product.options[1].token!!.toToken<PRODUCT_OPTION>()

        updateBarcode(option1Token, "Table_Taken")

        assertThatThrownBy {
            preferencesService.updateFulfillmentPreferences(
                brandToken = brand.token,
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = option2Token.id,
                        fulfillmentBarcodes = listOf("Table_Taken"),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            )
        }.isBadRequest("Fulfillment barcode Table_Taken is already used—every option must have a unique barcode.")
    }

    @Test
    fun `rejects barcodes that exist on another option with a plural message`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        settingsMutator.writeSingleValue(ENABLE_FBF_OOS_PREFERENCES_260611, true, brand.token.id)
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val option1Token = product.options[0].token!!.toToken<PRODUCT_OPTION>()
        val option2Token = product.options[1].token!!.toToken<PRODUCT_OPTION>()

        updateBarcodes(option1Token, listOf("Taken_A", "Taken_B"))

        assertThatThrownBy {
            updateBarcodes(option2Token, listOf("Taken_A", "Taken_B"))
        }.isBadRequest().hasMessageMatching(
            "Fulfillment barcodes (Taken_A, Taken_B|Taken_B, Taken_A) are already used—" +
                "every option must have a unique barcode\\.",
        )
    }

    private fun createEnrolledOption(): Token<PRODUCT_OPTION> {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        settingsMutator.writeSingleValue(ENABLE_FBF_OOS_PREFERENCES_260611, true, brand.token.id)
        val product = productBuilderProvider.get().build(brand)
        return product.options.single().token!!.toToken<PRODUCT_OPTION>()
    }

    private fun brandTokenFor(optionToken: Token<PRODUCT_OPTION>): Token<BRAND> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByTokens(session, listOf(optionToken)).single().brandToken
        }
    }

    private fun updateBarcode(optionToken: Token<PRODUCT_OPTION>, barcode: String) {
        preferencesService.updateFulfillmentPreferences(
            brandToken = brandTokenFor(optionToken),
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = optionToken.id,
                    fulfillmentBarcodes = listOf(barcode),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )
    }

    private fun updateBarcodes(optionToken: Token<PRODUCT_OPTION>, barcodes: List<String>) {
        preferencesService.updateFulfillmentPreferences(
            brandToken = brandTokenFor(optionToken),
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = optionToken.id,
                    fulfillmentBarcodes = barcodes,
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )
    }

    private fun seedPreferencesAndBarcodes(
        optionToken: Token<PRODUCT_OPTION>,
        fulfillmentBarcodes: List<String>,
    ) {
        val brandToken = brandTokenFor(optionToken)
        transactor.callPrimary { session ->
            val dbPreferences = preferencesFactory.createOrUpdate(
                session = session,
                brandToken = brandToken,
                productOptionToken = optionToken,
                existing = null,
            )
            barcodesFactory.createOrUpdate(
                session = session,
                fulfillmentPreferences = dbPreferences,
                fulfillmentBarcodes = fulfillmentBarcodes,
                currentFulfillmentBarcodes = listOf(),
            )
        }
    }

    private fun findBarcodeRowIds(optionToken: Token<PRODUCT_OPTION>): List<Id<DbCatalogProductOptionFulfillmentBarcode>> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionFulfillmentBarcodeQueries.findByOptionTokens(session, listOf(optionToken)).map { it.id }
        }
    }

    private fun findBarcodes(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
    ): List<String> {
        return ProductOptionFulfillmentBarcodeQueries.findByOptionTokens(session, listOf(optionToken))
            .map { it.fulfillmentBarcode }
    }
}
