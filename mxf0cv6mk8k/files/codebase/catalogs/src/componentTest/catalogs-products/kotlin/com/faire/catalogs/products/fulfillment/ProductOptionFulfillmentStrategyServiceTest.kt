package com.faire.catalogs.products.fulfillment

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object ProductOptionFulfillmentStrategyServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionFulfillmentStrategyServiceTest {
    @MiskTestModule
    private val module = ProductOptionFulfillmentStrategyServiceTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var fulfillmentStrategyService: ProductOptionFulfillmentStrategyService

    @Test
    fun `getRecordedFulfillmentStrategies returns only explicit rows and omits missing options`() {
        val fbfBrand = serviceEventFixture.createBrand()
        val fbbBrand = serviceEventFixture.createBrand()
        val unsetBrand = serviceEventFixture.createBrand()

        val fbfOptionToken = productBuilderProvider.get().build(fbfBrand).options.single().token!!.toToken<PRODUCT_OPTION>()
        val fbbOptionToken = productBuilderProvider.get().build(fbbBrand).options.single().token!!.toToken<PRODUCT_OPTION>()
        val unsetOptionToken = productBuilderProvider.get().build(unsetBrand).options.single().token!!.toToken<PRODUCT_OPTION>()

        fulfillmentStrategyService.updateFulfillmentStrategies(
            listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = fbfOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = fbbOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                ),
            ),
        )

        val recordedStrategies = fulfillmentStrategyService.getRecordedFulfillmentStrategies(
            listOf(fbfOptionToken, fbbOptionToken, unsetOptionToken),
        )

        assertThat(recordedStrategies).containsOnlyKeys(fbfOptionToken, fbbOptionToken)
        assertThat(recordedStrategies.getValue(fbfOptionToken))
            .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        assertThat(recordedStrategies.getValue(fbbOptionToken))
            .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
    }

    @Test
    fun `getFulfillmentStrategies defaults missing rows to fulfilled by brand`() {
        val brand = serviceEventFixture.createBrand()
        val optionToken = productBuilderProvider.get().build(brand).options.single().token!!.toToken<PRODUCT_OPTION>()

        val entries = fulfillmentStrategyService.getFulfillmentStrategies(listOf(optionToken))

        assertThat(entries.single().fulfillmentStrategy)
            .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
    }

    @Test
    fun `getFulfillmentStrategies returns recorded and default strategies for each requested option`() {
        val brand = serviceEventFixture.createBrand()
        val options = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
            .options
        val fbfOptionToken = options[0].token!!.toToken<PRODUCT_OPTION>()
        val unsetOptionToken = options[1].token!!.toToken<PRODUCT_OPTION>()
        fulfillmentStrategyService.updateFulfillmentStrategies(
            listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = fbfOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
            ),
        )

        val entries = fulfillmentStrategyService.getFulfillmentStrategies(listOf(fbfOptionToken, unsetOptionToken))

        assertThat(entries.associate { it.productOptionToken to it.fulfillmentStrategy }).containsExactlyEntriesOf(
            mapOf(
                fbfOptionToken.id to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                unsetOptionToken.id to ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
            ),
        )
    }
}
