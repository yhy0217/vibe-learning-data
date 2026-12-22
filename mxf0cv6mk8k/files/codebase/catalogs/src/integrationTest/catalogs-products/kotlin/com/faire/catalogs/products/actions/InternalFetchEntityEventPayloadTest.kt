package com.faire.catalogs.products.actions

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.eventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.retailers.internal_service.FetchEntitiesData
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.scenario.TestScenarioRunner
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.common.proto.Token as TokenProto

@TagProductArea(ProductArea.INTERNAL_API)
@MiskTest(startService = true)
internal class InternalFetchEntityEventPayloadTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        product = testScenario.product
    }

    @Test
    fun `requesting single entity`() {
        val token = product.token!!.toToken<PRODUCT>()
        val expectedProductEvent = getExpectedProductEvent(token)
        val request = FetchEntitiesRequest(
            entitiesData = listOf(
                FetchEntitiesData(
                    token = token.id,
                    fetchRelatedEntitiesType = listOf(TokenProto.Type.PRODUCT),
                ),
            ),
        )

        val response = catalogsRPCServiceClient.InternalFetchEntityEventPayload().executeBlocking(request)

        with(response.entities.single()) {
            val clazz = ProductEvent::class.java
            assertThat(entityStreamName).isEqualTo(eventStreamName(clazz).streamName)
            assertThat(gson.fromJson(entityJson, clazz)).isEqualTo(expectedProductEvent)
        }
    }

    @Test
    fun `requesting multiple entities`() {
        val product2 = productBuilderProvider.get().build(brand)
        val productToken1 = product.token!!.toToken<PRODUCT>()
        val productToken2 = product2.token!!.toToken<PRODUCT>()
        val productOptionToken1 = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val expectedProductEvent1 = getExpectedProductEvent(productToken1)
        val expectedProductEvent2 = getExpectedProductEvent(productToken2)
        val expectedProductOptionEvent1 = getExpectedProductOptionEvent(productOptionToken1)

        val response = catalogsRPCServiceClient.InternalFetchEntityEventPayload().executeBlocking(
            FetchEntitiesRequest(
                entitiesData = listOf(
                    FetchEntitiesData(
                        token = productToken1.id,
                        fetchRelatedEntitiesType = listOf(TokenProto.Type.PRODUCT),
                    ),
                    FetchEntitiesData(
                        token = productOptionToken1.id,
                        fetchRelatedEntitiesType = listOf(TokenProto.Type.PRODUCT_OPTION),
                    ),
                    FetchEntitiesData(
                        token = productToken2.id,
                        fetchRelatedEntitiesType = listOf(TokenProto.Type.PRODUCT),
                    ),
                ),
            ),
        )

        assertThat(response.entities).hasSize(3)

        val optionEventClazz = ProductOptionEvent::class.java
        val optionEventStreamName = eventStreamName(optionEventClazz).streamName
        val optionJson = response.entities.single { it.entityStreamName == optionEventStreamName }.entityJson
        assertThat(gson.fromJson(optionJson, optionEventClazz)).isEqualTo(expectedProductOptionEvent1)

        val productEventClazz = ProductEvent::class.java
        val productEventStreamName = eventStreamName(productEventClazz).streamName
        val productEntities = response.entities.filter { it.entityStreamName == productEventStreamName }

        assertThat(productEntities).hasSize(2)
        val productEvents = productEntities.map { gson.fromJson(it.entityJson, productEventClazz) }
        assertThat(productEvents).containsExactlyInAnyOrder(expectedProductEvent1, expectedProductEvent2)
    }

    @Test
    fun `requesting related options by product token includes soft-deleted options`() {
        val softDeletedProduct = productBuilderProvider.get()
            .setLifecycleState(SOFT_DELETED)
            .build(brand)
        val productToken = softDeletedProduct.token!!.toToken<PRODUCT>()
        val productOptionToken = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findOptionTokensForProducts(session, setOf(productToken))
                .getValue(productToken)
                .single()
        }
        val expectedProductEvent = getExpectedProductEvent(productToken)
        val expectedProductOptionEvent = getExpectedProductOptionEvent(productOptionToken)

        assertThat(softDeletedProduct.options).isEmpty()

        val response = catalogsRPCServiceClient.InternalFetchEntityEventPayload().executeBlocking(
            FetchEntitiesRequest(
                entitiesData = listOf(
                    FetchEntitiesData(
                        token = productToken.id,
                        fetchRelatedEntitiesType = listOf(
                            TokenProto.Type.PRODUCT,
                            TokenProto.Type.PRODUCT_OPTION,
                        ),
                    ),
                ),
            ),
        )

        val productEventStreamName = eventStreamName(ProductEvent::class.java).streamName
        val productEvent = response.entities
            .single { it.entityStreamName == productEventStreamName }
            .let { gson.fromJson(it.entityJson, ProductEvent::class.java) }
        assertThat(productEvent).isEqualTo(expectedProductEvent)

        val optionEventStreamName = eventStreamName(ProductOptionEvent::class.java).streamName
        val productOptionEvent = response.entities
            .single { it.entityStreamName == optionEventStreamName }
            .let { gson.fromJson(it.entityJson, ProductOptionEvent::class.java) }
        assertThat(productOptionEvent).isEqualTo(expectedProductOptionEvent)
    }

    @Test
    fun `requesting inventory locations by brand token`() {
        val brandToken = brand.token
        val expectedLocationEvent = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).getEvent(wireAdapter)
        }

        val response = catalogsRPCServiceClient.InternalFetchEntityEventPayload().executeBlocking(
            FetchEntitiesRequest(
                entitiesData = listOf(
                    FetchEntitiesData(
                        token = brandToken.id,
                        fetchRelatedEntitiesType = listOf(TokenProto.Type.INVENTORY_LOCATION),
                    ),
                ),
            ),
        )

        with(response.entities.single()) {
            val clazz = InventoryLocationEvent::class.java
            assertThat(entityStreamName).isEqualTo(eventStreamName(clazz).streamName)
            assertThat(gson.fromJson(entityJson, clazz)).isEqualTo(expectedLocationEvent)
        }
    }

    private fun getExpectedProductEvent(token: Token<PRODUCT>): ProductEvent {
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, token)
            dbProduct.getEvent(wireAdapter)
        }
    }

    private fun getExpectedProductOptionEvent(token: Token<PRODUCT_OPTION>): ProductOptionEvent {
        return transactor.callPrimary { session ->
            val dbProductOption = ProductOptionQueries.findByToken(session, token)
            dbProductOption.getEvent(wireAdapter)
        }
    }
}
