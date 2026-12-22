package com.faire.product

import com.faire.address.DbAddress
import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandMinimums
import com.faire.brand.DbBrand
import com.faire.brand.FakeBrandMinimums
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.email.marketing.providers.product.EmailProductProviderCaller
import com.faire.email.marketing.providers.product.FakeEmailProductProviderCaller
import com.faire.localization.LocalizableStringIdentifier
import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724
import com.faire.proto.data.ProductVariationType
import com.faire.retailers.DbRetailer
import com.faire.retailers.DbRetailerMarketingSetting
import com.faire.retailers.DbRetailerStore
import com.faire.retailers.terms.DbRetailerTerms
import com.faire.settings.SettingsMutator
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.DbAccountUser
import com.faire.users.DbUser
import com.faire.users.RetailerDbSeeder
import com.faire.users.retailerToken
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeFakeModule
import com.faire.vendor.braze.client_data.BrazeBackInStockData
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val CRDB_COLOR = "Red"
private const val CRDB_SIZE = "Large"
private const val DYNAMO_COLOR = "Rouge"
private const val DYNAMO_SIZE = "Grand"

@TagProductArea(ProductArea.BRAZE)
internal class BackInStockBrazeEventSenderDynamoVariationTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbAccountUser::class,
            DbAddress::class,
            DbBrand::class,
            DbRetailer::class,
            DbRetailerMarketingSetting::class,
            DbRetailerStore::class,
            DbRetailerTerms::class,
            DbUser::class,
        )
        .addModules(
            BackendDbInfraTestModule,
            TestBackendProductEventConsumerModule,
            TestBackendProductVariationMapEventConsumerModule,
            BrazeFakeModule,
            TestBackendProductDynamoLocalizationModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<EmailProductProviderCaller>().to<FakeEmailProductProviderCaller>()
                    bind<BrandMinimums>().to<FakeBrandMinimums>()
                    bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
                    MapBinder.newMapBinder(
                        binder(),
                        object : TypeLiteral<Class<out BrazeEventParameters>>() {},
                        object : TypeLiteral<BrazeEventName>() {},
                    )
                }
            },
        )
        .withClassUnderTest(BackInStockBrazeEventSender::class)
        .addOverrideModules(TestWireAdapterModule)
        .build()

    @Inject
    private lateinit var eventSender: BackInStockBrazeEventSender

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dynamoTranslationSeeder: ProductDynamoTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `compile uses the Dynamo-resolved product option variation`() {
        val (productToken, productOptionToken) = createProductWithOption()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        dynamoTranslationSeeder.seedVariationValues(
            productOptionToken = productOptionToken,
            translationsBySourceValue = mapOf(
                CRDB_COLOR to DYNAMO_COLOR,
                CRDB_SIZE to DYNAMO_SIZE,
            ),
        )

        val variation = compile(productToken, productOptionToken).product!!.variation

        assertThat(variation).isEqualTo("$DYNAMO_COLOR / $DYNAMO_SIZE")
    }

    @Test
    fun `compile falls back to the CRDB variation value when a Dynamo translation is missing`() {
        val (productToken, productOptionToken) = createProductWithOption()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        dynamoTranslationSeeder.seedVariationValues(
            productOptionToken = productOptionToken,
            translationsBySourceValue = mapOf(CRDB_COLOR to DYNAMO_COLOR),
        )

        val variation = compile(productToken, productOptionToken).product!!.variation

        assertThat(variation).isEqualTo("$DYNAMO_COLOR / $CRDB_SIZE")
    }

    @Test
    fun `compile falls back to the CRDB product option variation when the Dynamo read gate is off`() {
        val (productToken, productOptionToken) = createProductWithOption()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)
        dynamoTranslationSeeder.seedVariationValues(
            productOptionToken = productOptionToken,
            translationsBySourceValue = mapOf(
                CRDB_COLOR to DYNAMO_COLOR,
                CRDB_SIZE to DYNAMO_SIZE,
            ),
        )

        val variation = compile(productToken, productOptionToken).product!!.variation

        assertThat(variation).isEqualTo("$CRDB_COLOR / $CRDB_SIZE")
    }

    private fun createProductWithOption(): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> {
        val brandToken = brandDbSeeder.seed()
        val product = serviceEventFixture.createProduct(brandToken = brandToken)
        serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brandToken,
            entries = listOf(
                variationMapEntry("Color", ProductVariationType.COLOR, CRDB_COLOR),
                variationMapEntry("Size", ProductVariationType.SIZE, CRDB_SIZE),
            ),
        )
        val option = serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(name = "Color", value = CRDB_COLOR),
                ProductOptionEvent.ProductVariation(name = "Size", value = CRDB_SIZE),
            ),
        )
        return product.token to option.token
    }

    private fun variationMapEntry(
        name: String,
        type: ProductVariationType,
        value: String,
    ): ProductVariationMapEvent.Entry {
        return ProductVariationMapEvent.Entry(
            name = name,
            type = type,
            values = listOf(
                ProductVariationMapEvent.Value(
                    value = value,
                    orderIndex = 0,
                    images = listOf(),
                    valueLocalizableStringId = LocalizableStringIdentifier.generate(),
                ),
            ),
        )
    }

    private fun compile(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): BrazeBackInStockData {
        val retailerToken = retailerDbSeeder.seed().retailerToken()
        val result = eventSender.compile(
            BackInStockBrazeEventParameters(
                productToken = productToken,
                productOptionToken = productOptionToken,
                retailerToken = retailerToken,
            ),
        ) as BrazeCompilationResult.Success
        return result.properties.brazeBackInStockData!!
    }
}
