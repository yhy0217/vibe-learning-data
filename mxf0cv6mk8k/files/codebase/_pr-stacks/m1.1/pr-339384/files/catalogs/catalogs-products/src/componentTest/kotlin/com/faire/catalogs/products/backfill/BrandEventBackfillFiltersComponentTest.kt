package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import com.faire.api.BadRequestException
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.fulfillment.DbCatalogProductOptionFulfillmentPreferences
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentBarcode
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductLifecycleStateService
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.catalogs.proto.BrandBackfillFilterParams
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.EventBackfillClientFactory
import com.faire.core.event.EventWrapper
import com.faire.core.event.FakeEventBackfillClient
import com.faire.core.event.FakeEventBackfillClientFactory
import com.faire.core.event.NamedEventBackfillFilterParamsDecoder
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.event.TokenNamedPublishableEntityBackfill
import com.faire.core.event.TokenNamedPublishableEntityBackfillParameters
import com.faire.core.event.eventWrapperType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object BrandEventBackfillFiltersComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<EventBackfillClientFactory>().to<FakeEventBackfillClientFactory>()
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandEventBackfillFiltersComponentTest {
    @MiskTestModule
    private val module = BrandEventBackfillFiltersComponentTestModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productLifecycleStateService: ProductLifecycleStateService

    @Inject
    private lateinit var preferencesFactory: DbCatalogProductOptionFulfillmentPreferences.Factory

    @Inject
    private lateinit var barcodesFactory: DbCatalogProductOptionFulfillmentBarcode.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var eventBackfillClient: FakeEventBackfillClient

    @Inject
    private lateinit var filterParamsDecoder: NamedEventBackfillFilterParamsDecoder

    @Inject
    private lateinit var gson: Gson

    @BeforeEach
    fun setUp() {
        eventBackfillClient.reset()
    }

    @Test
    fun `BRAND_NON_DELETED_PRODUCTS publishes matching non-deleted products and excludes soft-deleted and other brands`() {
        val targetBrand = serviceEventFixture.createBrand()
        val otherBrand = serviceEventFixture.createBrand()

        val activeProductToken = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(targetBrand)
            .token!!
            .toToken<PRODUCT>()
        val draftProductToken = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(targetBrand)
            .token!!
            .toToken<PRODUCT>()
        val softDeletedProductToken = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(targetBrand)
            .token!!
            .toToken<PRODUCT>()
        productLifecycleStateService.deleteProduct(softDeletedProductToken, source = null)

        productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(otherBrand)

        eventBus.clearEvents<ProductEvent>()

        runBackfill(
            filterName = BrandNonDeletedProductsEventBackfillFilter.FILTER_NAME,
            brandTokens = listOf(targetBrand.token),
            targetServiceName = ALL_SERVICES_UNSAFE,
        )

        val publishedEvents = eventBus.takeEvents<ProductEvent>()
        assertThat(publishedEvents.map { it.token })
            .containsExactlyInAnyOrder(activeProductToken, draftProductToken)
    }

    @Test
    fun `BRAND_PRODUCT_OPTIONS publishes matching brand options and excludes other brands`() {
        val targetBrand = serviceEventFixture.createBrand()
        val otherBrand = serviceEventFixture.createBrand()

        val targetProduct = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(targetBrand)
        val expectedOptionTokens = targetProduct.options.map { it.token!!.toToken<PRODUCT_OPTION>() }

        productBuilderProvider.get()
            .addVariations("size", "Small")
            .build(otherBrand)

        eventBus.clearEvents<ProductOptionEvent>()

        runBackfill(
            filterName = BrandProductOptionsEventBackfillFilter.FILTER_NAME,
            brandTokens = listOf(targetBrand.token),
            targetServiceName = ALL_SERVICES_UNSAFE,
        )

        val publishedEvents = eventBus.takeEvents<ProductOptionEvent>()
        assertThat(publishedEvents.map { it.token })
            .containsExactlyInAnyOrderElementsOf(expectedOptionTokens)
    }

    @Test
    fun `BRAND_FULFILLMENT_PREFERENCES publishes valid preferences, excludes other brands, and skips orphan rows`() {
        val targetBrand = serviceEventFixture.createBrand()
        val otherBrand = serviceEventFixture.createBrand()

        val targetProduct = productBuilderProvider.get().build(targetBrand)
        val targetProductToken = targetProduct.token!!.toToken<PRODUCT>()
        val validOptionToken = targetProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        val otherProduct = productBuilderProvider.get().build(otherBrand)
        val otherOptionToken = otherProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        val orphanOptionToken = Token.generate<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            val validPrefs = preferencesFactory.create(
                session = session,
                productOptionToken = validOptionToken,
                brandToken = targetBrand.token,
            )
            barcodesFactory.createOrUpdate(
                session = session,
                fulfillmentPreferences = validPrefs,
                fulfillmentBarcodes = listOf("BC_VALID_1"),
                currentFulfillmentBarcodes = listOf(),
            )
            preferencesFactory.create(
                session = session,
                productOptionToken = otherOptionToken,
                brandToken = otherBrand.token,
            )
            session.doWork { conn ->
                conn.prepareStatement(
                    """
                    INSERT INTO product_option_fulfillment_preferences (
                        id,
                        product_option_token,
                        brand_token,
                        fulfilled_by_faire_out_of_stock_behavior,
                        version,
                        created_at,
                        updated_at
                    ) VALUES (?, ?, ?, 'STOP_SELLING', 0, NOW(), NOW())
                    """.trimIndent(),
                ).use { stmt ->
                    stmt.setLong(1, Id.generate<DbCatalogProductOptionFulfillmentPreferences>().id)
                    stmt.setString(2, orphanOptionToken.id)
                    stmt.setString(3, targetBrand.token.id)
                    stmt.executeUpdate()
                }
            }
        }

        eventBus.clearEvents<ProductOptionFulfillmentPreferencesEvent>()

        runBackfill(
            filterName = BrandFulfillmentPreferencesEventBackfillFilter.FILTER_NAME,
            brandTokens = listOf(targetBrand.token),
            targetServiceName = ALL_SERVICES_UNSAFE,
        )

        val publishedEvents = eventBus.takeEvents<ProductOptionFulfillmentPreferencesEvent>()
        assertThat(publishedEvents).hasSize(1)
        val published = publishedEvents.single()
        assertThat(published.productOptionToken).isEqualTo(validOptionToken)
        assertThat(published.productToken).isEqualTo(targetProductToken)
        assertThat(published.brandToken).isEqualTo(targetBrand.token)
        assertThat(published.fulfillmentBarcodes).containsExactly("BC_VALID_1")
    }

    @Test
    fun `forwards excludedConsumerNames end-to-end when targeting a specific service`() {
        val targetBrand = serviceEventFixture.createBrand()
        val productToken = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(targetBrand)
            .token!!
            .toToken<PRODUCT>()

        eventBus.clearEvents<ProductEvent>()

        runBackfill(
            filterName = BrandNonDeletedProductsEventBackfillFilter.FILTER_NAME,
            brandTokens = listOf(targetBrand.token),
            targetServiceName = "shipping-worker",
            excludedConsumerNames = "ShipBobPushConsumer, SecondaryConsumer",
        )

        assertThat(eventBus.takeEvents<ProductEvent>()).isEmpty()

        val request = eventBackfillClient.requests.single()
        assertThat(request.excludedConsumerNames)
            .containsExactlyInAnyOrder("ShipBobPushConsumer", "SecondaryConsumer")
        val eventWrapper = gson.fromJson<EventWrapper<ProductEvent>>(
            request.events.single(),
            ProductEvent::class.eventWrapperType(),
        )
        assertThat(eventWrapper.event.token).isEqualTo(productToken)
    }

    @Test
    fun `validates BrandBackfillFilterParams rejecting empty, oversized, and non-brand tokens`() {
        assertThatThrownBy {
            filterParamsDecoder.decodeAndValidate(
                parametersClass = BrandBackfillFilterParams::class,
                filterParamsJson = """{"brandTokens":[]}""",
            )
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("brandTokens: must be at least 1")

        val tooManyBrandTokens = List(21) { "\"${Token.generate<BRAND>().id}\"" }.joinToString(",")
        assertThatThrownBy {
            filterParamsDecoder.decodeAndValidate(
                parametersClass = BrandBackfillFilterParams::class,
                filterParamsJson = """{"brandTokens":[$tooManyBrandTokens]}""",
            )
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("brandTokens: must be at most 20")

        val productToken = Token.generate<PRODUCT>()
        assertThatThrownBy {
            filterParamsDecoder.decodeAndValidate(
                parametersClass = BrandBackfillFilterParams::class,
                filterParamsJson = """{"brandTokens":["${productToken.id}"]}""",
            )
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("brandTokens")
    }

    private fun runBackfill(
        filterName: String,
        brandTokens: List<Token<BRAND>>,
        targetServiceName: String,
        excludedConsumerNames: String? = null,
    ) {
        val brandTokensJson = brandTokens.joinToString(",") { "\"${it.id}\"" }
        val run = backfila.createWetRun<TokenNamedPublishableEntityBackfill>(
            parameters = TokenNamedPublishableEntityBackfillParameters(
                filterName = filterName,
                filterParamsJson = """{"brandTokens":[$brandTokensJson]}""",
                targetServiceName = targetServiceName,
                excludedConsumerNames = excludedConsumerNames,
            ),
        )
        run.batchSize = 100
        run.execute()
    }
}
