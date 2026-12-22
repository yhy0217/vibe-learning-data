package com.faire.catalogs.products.fulfillment

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.products.service.ProductManager
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.addToVariationMap
import com.faire.product.buildUsaPrice
import com.faire.product.getOption
import com.faire.proto.data.FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
import com.faire.proto.data.FulfilledByFaireStatusType.PRE_ENROLLED
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object NewProductOptionFulfillmentStrategyInitializerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class NewProductOptionFulfillmentStrategyInitializerTest {
    @MiskTestModule
    private val module = NewProductOptionFulfillmentStrategyInitializerTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productManager: ProductManager

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `creating options for a FBF brand on FBF multi location with a FAIRE location starts them on multi location`() {
        val fbfBrand = serviceEventFixture.createBrand(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true, fbfBrand.token.id)
        createFaireLocation(fbfBrand)

        val optionTokens = productBuilderProvider.get().build(fbfBrand).optionTokens()

        assertThat(recordedFulfillmentStrategies(optionTokens))
            .containsOnlyKeys(optionTokens)
            .allSatisfy { _, strategy -> assertThat(strategy).isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION) }
    }

    @Test
    fun `creating options for a pre-enrolled brand on FBF multi location with a FAIRE location uses multi location`() {
        val preEnrolledBrand = serviceEventFixture.createBrand(fulfilledByFaireStatus = PRE_ENROLLED)
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true, preEnrolledBrand.token.id)
        createFaireLocation(preEnrolledBrand)

        val optionTokens = productBuilderProvider.get().build(preEnrolledBrand).optionTokens()

        assertThat(recordedFulfillmentStrategies(optionTokens))
            .containsOnlyKeys(optionTokens)
            .allSatisfy { _, strategy -> assertThat(strategy).isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION) }
    }

    @Test
    fun `creating options for a FBF brand on FBF multi location without a FAIRE location keeps the default strategy`() {
        val fbfBrand = serviceEventFixture.createBrand(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true, fbfBrand.token.id)

        val optionTokens = productBuilderProvider.get().build(fbfBrand).optionTokens()

        assertThat(recordedFulfillmentStrategies(optionTokens)).isEmpty()
    }

    @Test
    fun `creating options for a FBF brand off FBF multi location records no fulfillment strategy`() {
        val fbfBrand = serviceEventFixture.createBrand(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, fbfBrand.token.id)
        createFaireLocation(fbfBrand)

        val optionTokens = productBuilderProvider.get().build(fbfBrand).optionTokens()

        assertThat(recordedFulfillmentStrategies(optionTokens)).isEmpty()
    }

    @Test
    fun `creating options for a brand not on FBF records no fulfillment strategy`() {
        val brand = serviceEventFixture.createBrand()
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true, brand.token.id)
        createFaireLocation(brand)

        val optionTokens = productBuilderProvider.get().build(brand).optionTokens()

        assertThat(recordedFulfillmentStrategies(optionTokens)).isEmpty()
    }

    @Test
    fun `adding an option after FBF multi location is enabled starts only the new option on multi location`() {
        val fbfBrand = serviceEventFixture.createBrand(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, fbfBrand.token.id)
        val product = buildProductWithOptionA(fbfBrand)
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true, fbfBrand.token.id)
        createFaireLocation(fbfBrand)

        val updatedProduct = productManager.updateProduct(
            product.toBrandProductUpdate().copy(
                options = listOf(
                    ProductOption(variations = listOf(ProductVariation("letter", "B")))
                        .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 45_00L, retailPriceMinor = 90_00L))
                        .toBrandProductOptionUpdate(),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::options)
                    .add(BrandProductUpdate::variationMap)
                    .build(),
            ).addToVariationMap("letter", "B"),
        )

        val newOptionToken = updatedProduct.getOption("B").token!!.toToken<PRODUCT_OPTION>()
        val existingOptionToken = product.getOption("A").token!!.toToken<PRODUCT_OPTION>()
        assertThat(recordedFulfillmentStrategies(listOf(newOptionToken, existingOptionToken)))
            .containsExactlyEntriesOf(mapOf(newOptionToken to FULFILLED_BY_FAIRE_MULTI_LOCATION))
    }

    private fun buildProductWithOptionA(brand: BrandEvent): Product = productBuilderProvider.get()
        .addProductOptions(
            ProductOption(variations = listOf(ProductVariation("letter", "A")))
                .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 50_00L, retailPriceMinor = 100_00L)),
        )
        .build(brand)

    private fun Product.optionTokens(): List<Token<PRODUCT_OPTION>> = options.map { it.token!!.toToken() }

    private fun createFaireLocation(brand: BrandEvent) {
        transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>(),
                managedBy = InventoryLocationManagedBy.FAIRE,
            )
        }
    }

    private fun recordedFulfillmentStrategies(
        optionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionFulfillmentStrategyQueries.findByOptionTokens(session, optionTokens)
                .associate { it.productOptionToken to it.fulfillmentStrategy }
        }
    }
}
