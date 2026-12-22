package com.faire.catalogs.products.internal

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.internal.service.ShopIntegrationProductsService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.images.ImagesCdnHostProvider
import com.faire.images.createImage
import com.faire.images.imageUrl
import com.faire.orders.international.upsertKnownTariffCode
import com.faire.product.ProductCreationSource.Companion.SHOP_INTEGRATION_SOURCE
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.data.ProductVariationType
import com.faire.proto.measurements.MassUnit
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object ShopIntegrationProductsServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopIntegrationProductsServiceTest {
    @MiskTestModule
    private val module = ShopIntegrationProductsServiceTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopIntegrationProductsService: ShopIntegrationProductsService

    @Inject
    private lateinit var imagesCdnHostProvider: ImagesCdnHostProvider

    @Inject
    private lateinit var configVars: ConfigVars

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        configVars.overrideConfigValue(BackendConfigKey.FASTLY_CDN_URL, "https://faire-cdn.example.test")

        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `option with invalid tariff code is created without tariff code`() {
        serviceEventFixture.upsertKnownTariffCode("555555", false)

        val redOptionImageUrl = imagesCdnHostProvider.imageUrl("red.png")
        val redOptionImageToken = serviceEventFixture.createImage(Image(url = redOptionImageUrl)).token.id

        val redOptionPrices = constructSingleInternalPrice(
            wholesalePriceCents = 10L,
            retailPriceCents = 20L,
            currency = "USD",
        )

        val redOptionToCreate = CreateInternalProductOption(
            idempotenceToken = "option1_idempotence_token",
            variations = listOf(InternalProductOption.Variation("color", "red")),
            imageTokens = listOf(redOptionImageToken),
            sku = "o1",
            lifecycleState = PUBLISHED,
            prices = redOptionPrices,
            tariffCode = "555555",
            weight = 10.0,
            massUnit = MassUnit.OUNCES,
        )

        val productToCreate = CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "product_name",
            imageTokens = listOf(redOptionImageToken),
            lifecycleState = DRAFT,
            variationMap = ProductVariationMap(
                listOf(Entry("color", listOf("red", "blue", "green", "purple", "violet"), ProductVariationType.COLOR)),
            ),
            unitMultiplier = 4,
            minOrderQuantity = 4,
            options = listOf(
                redOptionToCreate,
            ),
            description = "... some description ...",
        )

        val product = shopIntegrationProductsService.createProduct(
            brandToken = brand.token,
            product = productToCreate,
            source = SHOP_INTEGRATION_SOURCE,
        )

        assertThat(productToCreate.options.single().tariffCode).isEqualTo("555555")
        assertThat(product.options.single().tariffCode).isNull()
    }

    private fun constructSingleInternalPrice(
        wholesalePriceCents: Long,
        retailPriceCents: Long,
        currency: String,
    ): List<InternalProductOption.Price> {
        return listOf(
            InternalProductOption.Price(
                wholesalePrice = moneyOf(wholesalePriceCents, currencyCode = currency),
                retailPrice = moneyOf(retailPriceCents, currencyCode = currency),
            ),
        )
    }
}
