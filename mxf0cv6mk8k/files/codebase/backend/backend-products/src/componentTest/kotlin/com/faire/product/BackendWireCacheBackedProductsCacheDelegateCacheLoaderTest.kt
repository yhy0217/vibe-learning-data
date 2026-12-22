package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.client.RPCCatalogsServiceClientAdapter
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.DynamoLocalizableWireCache
import com.faire.core.cache.FakeWireCache
import com.faire.core.cache.WireCache
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.http.HttpCallInTransactionChecker
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.persistence.LocalizationTranslationsFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.Localizer
import com.faire.localization.bindDynamoLocalizationSettingsReadGate
import com.faire.persistence.Transactor
import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.test.asserts.containsExactly
import com.google.inject.multibindings.OptionalBinder
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.CATALOGS_MIGRATION)
internal class BackendWireCacheBackedProductsCacheDelegateCacheLoaderTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeCatalogsServiceClientModule)
        .addModules(FakeCatalogsRPCServiceClientDependenciesModule)
        .addModules(NoopEventPublisherModule)
        .addModules(object : KAbstractModule() {
            override fun configure() {
                bind<CatalogsServiceClient>().to<RPCCatalogsServiceClientAdapter>()
                bind<WireCache>().to<FakeWireCache>()
                bind<DynamoLocalizableWireCache>().toInstance(mockk())
                OptionalBinder.newOptionalBinder(binder(), BackendDynamoLocalizedProductLoader::class.java)
                    .setBinding()
                    .toInstance(mockk())
                bindTypeLiteral<Localizer<Product>>().toInstance(mockk())
                bindTypeLiteral<ActionScoped<LocalizationTranslationsFetcher>>().toInstance(ActionScoped.of(mockk()))
                install(ActionScopedLocaleKeyModule())
                binder().bindDynamoLocalizationSettingsReadGate(
                    TokenType.PRODUCT,
                    ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724,
                )
                // Component tests use a minimal Guice graph (no OkHttpClientModule); execute the loader block.
                val httpCallInTransactionChecker = mockk<HttpCallInTransactionChecker>()
                every { httpCallInTransactionChecker.allowHttpCallInTransaction<Any>(any()) } answers {
                    firstArg<() -> Any>().invoke()
                }
                bind<HttpCallInTransactionChecker>().toInstance(httpCallInTransactionChecker)
            }
        })
        .withClassUnderTest(BackendWireCacheBackedProductsCacheDelegateCacheLoader::class)
        .build()

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var cacheLoader: BackendWireCacheBackedProductsCacheDelegateCacheLoader

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var dynamoLocalizedProductLoader: BackendDynamoLocalizedProductLoader

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @Before
    fun setup() {
        clearMocks(dynamoLocalizedProductLoader)
        brandToken = brandDbSeeder.seed()
        productToken = transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = brandToken)
        }.token
        optionToken = transactor.callPrimary { session ->
            ProductOptionComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
            )
        }.token
    }

    @Test
    fun `getOwningBrands falls back to RPC`() {
        val notFoundLocallyTokens: List<Token<PRODUCT>> = listOf(
            Token.generate(),
            Token.generate(),
            Token.generate(),
        )
        val requestTokens = setOf(productToken) + notFoundLocallyTokens

        val result = cacheLoader.getOwningBrands(requestTokens)

        assertThat(result).containsExactly(productToken to brandToken)

        val rpcRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)
        assertThat(rpcRequests).singleElement()
            .extracting { it.productTokens }
            .asList()
            .containsExactlyInAnyOrderElementsOf(notFoundLocallyTokens.map { it.id })
    }

    @Test
    fun `getOwningBrandsForOptions - RPC is made for options`() {
        val notFoundLocallyTokens: List<Token<PRODUCT_OPTION>> = listOf(
            Token.generate(),
            Token.generate(),
            Token.generate(),
        )
        val requestTokens = setOf(optionToken) + notFoundLocallyTokens

        val result = cacheLoader.getOwningBrandsForOptions(requestTokens)

        assertThat(result).containsExactly(optionToken to brandToken)

        val rpcRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)
        assertThat(rpcRequests).singleElement()
            .extracting { it.optionTokens }
            .asList()
            .containsExactlyInAnyOrderElementsOf(notFoundLocallyTokens.map { it.id })
    }

    @Test
    fun `getProductTokensForOptions reads only the local database`() {
        val notFoundLocallyToken = Token.generate<PRODUCT_OPTION>()

        val result = cacheLoader.getProductTokensForOptions(setOf(optionToken, notFoundLocallyToken))

        assertThat(result).containsExactly(optionToken to productToken)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)).isEmpty()
    }

    @Test
    fun `reading from cache after product on insert succeeds`() {
        val newProductToken = Token.generate<PRODUCT>()

        // First call: product not in DB, falls through to RPC
        assertThat(cacheLoader.getOwningBrands(listOf(newProductToken))).isEmpty()
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)).hasSize(1)

        // Rate limited: no RPC on repeat request
        assertThat(cacheLoader.getOwningBrands(listOf(newProductToken))).isEmpty()
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)).isEmpty()

        // Advance past the rate limit window
        clock.advance(
            BackendWireCacheBackedProductsCacheDelegateCacheLoader.RATE_LIMIT_SINGLE_LOOKUP_TTL + Duration.ofSeconds(10),
        )

        // Rate limit expired: RPC fires again
        assertThat(cacheLoader.getOwningBrands(listOf(newProductToken))).isEmpty()
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)).hasSize(1)

        // Product arrives via replication — now resolvable locally without RPC
        transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = brandToken, token = newProductToken)
        }

        assertThat(cacheLoader.getOwningBrands(listOf(newProductToken))).containsEntry(newProductToken, brandToken)
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)).isEmpty()
    }

    @Test
    fun `multiple requests when product option doesn't exist are rate limited`() {
        val newOptionToken = Token.generate<PRODUCT_OPTION>()

        // Five lookups, only one RPC (rate limiting suppresses the rest)
        repeat(5) {
            assertThat(cacheLoader.getOwningBrandsForOptions(listOf(newOptionToken))).isEmpty()
        }
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)).hasSize(1)

        // Advance past the rate limit window
        clock.advance(Duration.ofSeconds(61))

        assertThat(cacheLoader.getOwningBrandsForOptions(listOf(newOptionToken))).isEmpty()
        assertThat(catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::InternalGetOwningBrands)).hasSize(1)

        // Option arrives via replication — now resolvable locally without RPC
        val newProductToken = transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = brandToken).token
        }
        transactor.callPrimary { session ->
            ProductOptionComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                productToken = newProductToken,
                token = newOptionToken,
            )
        }

        assertThat(cacheLoader.getOwningBrandsForOptions(listOf(newOptionToken))).containsEntry(newOptionToken, brandToken)
    }

    @Test
    fun `getProductsByTokens localizes opted-in products in the current locale from their raw entries`() {
        val localized = Product(token = productToken.id, name = "localized")
        every { dynamoLocalizedProductLoader.getProductsByTokens(listOf(productToken)) } returns
            mapOf(productToken to localized)

        val result = actionScope.create(mapOf()).inScope {
            cacheLoader.getProductsByTokens(LocaleKey.ENGLISH, listOf(productToken))
        }

        assertThat(result).containsExactly(productToken to localized)
    }

    @Test
    fun `getProductsByTokens reads opted-out products from the wire cache`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)
        stubLoaderProduct()

        val result = actionScope.create(mapOf()).inScope {
            cacheLoader.getProductsByTokens(LocaleKey.ENGLISH, listOf(productToken))
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `getProductsByTokens reads other locales from the wire cache`() {
        stubLoaderProduct()

        val result = actionScope.create(mapOf()).inScope {
            cacheLoader.getProductsByTokens(LocaleKey.FRENCH, listOf(productToken))
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `getRawProductsByTokens reads raw entries`() {
        val raw = Product(token = productToken.id, name = "raw")
        every { dynamoLocalizedProductLoader.getRawProductsByTokens(listOf(productToken)) } returns
            mapOf(productToken to raw)

        val result = cacheLoader.getRawProductsByTokens(listOf(productToken))

        assertThat(result).containsExactly(productToken to raw)
    }

    private fun stubLoaderProduct() {
        every { dynamoLocalizedProductLoader.getProductsByTokens(any()) } returns
            mapOf(productToken to Product(token = productToken.id, name = "localized"))
    }
}
