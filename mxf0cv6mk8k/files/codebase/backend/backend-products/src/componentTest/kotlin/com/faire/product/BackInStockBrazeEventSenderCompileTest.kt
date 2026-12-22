package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandMinimums
import com.faire.brand.DbBrand
import com.faire.brand.FakeBrandMinimums
import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_USER_NOTIFICATION
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.email.marketing.providers.product.EmailProductProviderCaller
import com.faire.email.marketing.providers.product.FakeEmailProductProviderCaller
import com.faire.retailers.DbRetailer
import com.faire.retailers.DbRetailerStore
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.DbAccountUser
import com.faire.users.DbUser
import com.faire.users.RetailerDbSeeder
import com.faire.users.RetailerSeed
import com.faire.users.retailerToken
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeFakeModule
import com.faire.vendor.braze.client_data.BrazeBackInStockData
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder
import jakarta.inject.Inject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BRAZE)
internal class BackInStockBrazeEventSenderCompileTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbAccountUser::class,
            DbBrand::class,
            DbRetailer::class,
            DbRetailerStore::class,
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

    @Test
    fun `compile expresses the brand minimum in the retailer's currency`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = serviceEventFixture.createProduct(brandToken = brandToken).token
        val retailerToken = retailerDbSeeder.seed(RetailerSeed(currency = CurrencyUnit.EUR)).retailerToken()

        val backInStockData = compile(productToken, retailerToken)

        assertThat(backInStockData.brand.minimumOrderAmount)
            .isEqualTo(moneyOf(BrandMinimums.DEFAULT_MINIMUM_AMOUNT_CENTS_USD, CurrencyUnit.EUR))
    }

    @Test
    fun `compile appends the notification token to the product url when provided`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = serviceEventFixture.createProduct(brandToken = brandToken).token
        val retailerToken = retailerDbSeeder.seed().retailerToken()
        val notificationToken = Token.generate<RETAILER_USER_NOTIFICATION>()

        val result = eventSender.compile(
            BackInStockBrazeEventParameters(
                productToken = productToken,
                productOptionToken = null,
                retailerToken = retailerToken,
                notificationToken = notificationToken,
            ),
        ) as BrazeCompilationResult.Success

        val url = result.properties.url!!.toHttpUrl()
        assertThat(url.queryParameter("notificationToken")).isEqualTo(notificationToken.id)
    }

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
