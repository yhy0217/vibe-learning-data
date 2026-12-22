package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandMinimums
import com.faire.brand.DbBrand
import com.faire.brand.FakeBrandMinimums
import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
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
import com.faire.proto.data.Product
import com.faire.retailers.DbRetailer
import com.faire.retailers.DbRetailerMarketingSetting
import com.faire.retailers.DbRetailerStore
import com.faire.retailers.terms.DbRetailerTerms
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

private const val CRDB_PRODUCT_NAME = "CRDB product name"
private const val DYNAMO_PRODUCT_NAME = "Dynamo product name"
private const val CRDB_SIMILAR_PRODUCT_NAME = "CRDB similar product name"
private const val DYNAMO_SIMILAR_PRODUCT_NAME = "Dynamo similar product name"

@TagProductArea(ProductArea.BRAZE)
internal class BackInStockBrazeEventSenderDynamoNameTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbAccountUser::class,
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
    private lateinit var emailProductProviderCaller: FakeEmailProductProviderCaller

    @Inject
    private lateinit var dynamoTranslationSeeder: ProductDynamoTranslationSeeder

    @Test
    fun `compile uses dynamo-resolved names for the product and its similar products`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedProduct(brandToken, CRDB_PRODUCT_NAME)
        val similarProductToken = seedProduct(brandToken, CRDB_SIMILAR_PRODUCT_NAME)
        dynamoTranslationSeeder.seedName(productToken, DYNAMO_PRODUCT_NAME)
        dynamoTranslationSeeder.seedName(similarProductToken, DYNAMO_SIMILAR_PRODUCT_NAME)
        emailProductProviderCaller.products = listOf(Product(token = similarProductToken.id))

        val backInStockData = compile(productToken, retailerDbSeeder.seed().retailerToken())

        assertThat(backInStockData.product.productName).isEqualTo(DYNAMO_PRODUCT_NAME)
        assertThat(backInStockData.otherProducts.map { it.productName })
            .containsExactly(DYNAMO_SIMILAR_PRODUCT_NAME)
    }

    @Test
    fun `compile falls back to the crdb name when dynamo has no translation`() {
        val productToken = seedProduct(brandDbSeeder.seed(), CRDB_PRODUCT_NAME)

        val backInStockData = compile(productToken, retailerDbSeeder.seed().retailerToken())

        assertThat(backInStockData.product.productName).isEqualTo(CRDB_PRODUCT_NAME)
    }

    private fun seedProduct(brandToken: Token<BRAND>, name: String): Token<PRODUCT> =
        serviceEventFixture.createProduct(brandToken = brandToken, name = name).token

    private fun compile(productToken: Token<PRODUCT>, retailerToken: Token<RETAILER>): BrazeBackInStockData {
        val result = eventSender.compile(
            BackInStockBrazeEventParameters(
                productToken = productToken,
                productOptionToken = null,
                retailerToken = retailerToken,
            ),
        ) as BrazeCompilationResult.Success
        return result.properties.brazeBackInStockData!!
    }
}
