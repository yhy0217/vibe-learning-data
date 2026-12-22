package com.faire.catalogs.replication

import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.BackendProductEventConsumer
import com.faire.product.BackendProductOptionEventConsumer
import com.faire.product.BackendProductOptionReplicationEventConsumer
import com.faire.product.BackendProductReplicationEventConsumer
import com.faire.product.ProductComponentTestFixture
import com.faire.product.ProductOptionQueries
import com.faire.product.ProductQueries
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.retailers.internal_service.FetchEntitiesData
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Named
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INTERNAL_API_ORDERS)
internal class RealEnsureProductReplicationFromCatalogsServiceTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeCatalogsServiceClientModule)
        .addModules(FakeCatalogsRPCServiceClientDependenciesModule)
        .addModules(object : KAbstractModule() {
            override fun configure() {
                install(ReplicatedEntityWriteEnforcerModule)
                bind<BackendProductReplicationEventConsumer>().to<BackendProductEventConsumer>()
                bind<BackendProductOptionReplicationEventConsumer>().to<BackendProductOptionEventConsumer>()
                bind<EnsureProductReplicationFromCatalogsService>().to<RealEnsureProductReplicationFromCatalogsService>()
                bind<EnsureInventoryLocationReplicationFromCatalogsService>().toInstance(mockk(relaxed = true))
            }
        })
        .withClassUnderTest(RealEnsureProductReplicationFromCatalogsService::class)
        .build()

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var realEnsureProductReplicationFromCatalogsService: RealEnsureProductReplicationFromCatalogsService

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer: FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    @Inject
    @field:Named("CatalogRpcRecorder")
    private lateinit var rpcClientRequestRecorder: FakeRpcClientRequestRecorder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var monolithProductToken: Token<PRODUCT>
    private lateinit var catalogsProductToken: Token<PRODUCT>
    private lateinit var catalogsProductOptionToken: Token<PRODUCT_OPTION>

    @Before
    fun setUp() {
        rpcClientRequestRecorder.clear()
        brandToken = brandDbSeeder.seed()

        // Direct sync bypasses catalogs events — needed to assert local-only vs catalogs replication.
        monolithProductToken = transactor.callPrimary { session ->
            ProductComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                token = Token.generate(),
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ).token
        }

        catalogsProductToken = catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(
            brandToken = brandToken,
            productToken = Token.generate(),
        ).token
        val productOptionEvent = catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
            .addProductOptionEventPayload(
                brandToken = brandToken,
                productToken = catalogsProductToken,
                token = Token.generate(),
            )
        catalogsProductOptionToken = productOptionEvent.token
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductOptionEventPayload(
            productOptionEvent.copy(lifecycleState = SOFT_DELETED),
        )
    }

    @Test
    fun `calls catalogs to force replication of product and options`() {
        confirmProductAndOptionDoNotExist(catalogsProductToken, catalogsProductOptionToken)

        realEnsureProductReplicationFromCatalogsService.checkAndForceProductOptionsReplication(
            productOptionTokens = setOf(catalogsProductOptionToken),
        )

        confirmProductAndOptionExists(monolithProductToken, null)
        confirmProductAndOptionExists(catalogsProductToken, catalogsProductOptionToken)

        assertThat(rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload))
            .hasSize(2)
            .containsExactlyInAnyOrder(
                FetchEntitiesRequest(
                    entitiesData = listOf(
                        FetchEntitiesData(
                            token = catalogsProductOptionToken.id,
                            fetchRelatedEntitiesType = listOf(PRODUCT_OPTION.protoType),
                        ),
                    ),
                ),
                FetchEntitiesRequest(
                    entitiesData = listOf(
                        FetchEntitiesData(
                            token = catalogsProductToken.id,
                            fetchRelatedEntitiesType = listOf(PRODUCT.protoType),
                        ),
                    ),
                ),
            )

        // Request again, should not call catalogs again
        realEnsureProductReplicationFromCatalogsService.checkAndForceProductOptionsReplication(
            productOptionTokens = setOf(catalogsProductOptionToken),
        )

        verifyCatalogsNotCalled()
    }

    @Test
    fun `calls catalogs to force replication of a product and its related options`() {
        confirmProductAndOptionDoNotExist(catalogsProductToken, catalogsProductOptionToken)

        realEnsureProductReplicationFromCatalogsService.checkAndForceProductsAndOptionsReplication(
            productTokens = setOf(catalogsProductToken),
        )

        confirmProductAndOptionExists(catalogsProductToken, catalogsProductOptionToken)

        assertThat(rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload))
            .containsExactly(
                FetchEntitiesRequest(
                    entitiesData = listOf(
                        FetchEntitiesData(
                            token = catalogsProductToken.id,
                            fetchRelatedEntitiesType = listOf(PRODUCT.protoType, PRODUCT_OPTION.protoType),
                        ),
                    ),
                ),
            )
    }

    @Test
    fun `calls catalogs to force replication of products`() {
        confirmProductAndOptionDoNotExist(catalogsProductToken, catalogsProductOptionToken)

        realEnsureProductReplicationFromCatalogsService.checkAndForceProductsReplication(
            productTokens = setOf(catalogsProductToken),
        )

        confirmProductAndOptionExists(monolithProductToken, null)
        confirmProductAndOptionExists(catalogsProductToken, productOptionToken = null)

        assertThat(rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload))
            .singleElement()
    }

    @Test
    fun `does not call catalogs to force replication if product and productOption already exist locally`() {
        // force replication once to make it exist locally
        realEnsureProductReplicationFromCatalogsService.checkAndForceProductOptionsReplication(
            productOptionTokens = setOf(catalogsProductOptionToken),
        )

        confirmProductAndOptionExists(catalogsProductToken, catalogsProductOptionToken)

        // Clear the requests
        rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload)

        val productVersionBeforeSecondReplication = getProductVersion(catalogsProductToken)
        val productOptionVersionBeforeSecondReplication = getProductOptionVersion(catalogsProductOptionToken)

        // force replication again should not fetch from catalogs again
        realEnsureProductReplicationFromCatalogsService.checkAndForceProductOptionsReplication(
            productOptionTokens = setOf(catalogsProductOptionToken),
        )

        verifyCatalogsNotCalled()

        // version changes if replication updates the product a second time
        val productVersionAfterSecondReplication = getProductVersion(catalogsProductToken)
        val productOptionVersionAfterSecondReplication = getProductOptionVersion(catalogsProductOptionToken)

        assertThat(productVersionAfterSecondReplication).isEqualTo(productVersionBeforeSecondReplication)
        assertThat(productOptionVersionAfterSecondReplication).isEqualTo(productOptionVersionBeforeSecondReplication)
    }

    @Test
    fun `throws exception if fetching options from catalogs fails`() {
        // clear event fixture to simulate failure fetching from catalogs
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.clearEventPayloads()

        assertThatThrownBy {
            realEnsureProductReplicationFromCatalogsService.checkAndForceProductOptionsReplication(
                productOptionTokens = setOf(catalogsProductOptionToken),
            )
        }
            .isInstanceOf(Exception::class.java)
            .hasMessage("Fetching missing entities from catalogs failed")
    }

    @Test
    fun `throws exception if fetching products from catalogs fails`() {
        // clear event fixture to simulate failure fetching from catalogs
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.clearEventPayloads()

        assertThatThrownBy {
            realEnsureProductReplicationFromCatalogsService.checkAndForceProductsReplication(
                productTokens = setOf(catalogsProductToken),
            )
        }
            .isInstanceOf(Exception::class.java)
            .hasMessage("Fetching missing entities from catalogs failed")
    }

    @Test
    fun `does not throw exception if fetching from catalogs fails and throwOnFailure = false`() {
        // clear event fixture to simulate failure fetching from catalogs
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.clearEventPayloads()

        // Does not throw
        realEnsureProductReplicationFromCatalogsService.checkAndAttemptProductsReplication(
            productTokens = setOf(catalogsProductToken),
        )
    }

    @Test
    fun `does not throw exception if fetching options from catalogs fails and throwOnFailure = false`() {
        // clear event fixture to simulate failure fetching from catalogs
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.clearEventPayloads()

        // Does not throw
        realEnsureProductReplicationFromCatalogsService.checkAndAttemptProductOptionsReplication(
            productOptionTokens = setOf(catalogsProductOptionToken),
        )

        confirmProductAndOptionDoNotExist(catalogsProductToken, catalogsProductOptionToken)
    }

    private fun getProductVersion(productToken: Token<PRODUCT>): Long {
        return transactor.callReplicaReadOnly { session ->
            ProductQueries.findByToken(session, productToken).version
        }
    }

    private fun getProductOptionVersion(productOptionToken: Token<PRODUCT_OPTION>): Long {
        return transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.findByToken(session, productOptionToken).version
        }
    }

    private fun verifyCatalogsNotCalled() {
        assertThat(rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload))
            .isEmpty()
    }

    private fun confirmProductAndOptionExists(productToken: Token<PRODUCT>, productOptionToken: Token<PRODUCT_OPTION>?) {
        transactor.callReplicaReadOnly { session ->
            assertThat(ProductQueries.existsWithToken(session, productToken))
                .`as`("Product with token $productToken should exist")
                .isTrue()

            if (productOptionToken != null) {
                assertThat(ProductOptionQueries.existsWithToken(session, productOptionToken))
                    .`as`("ProductOption with token $productOptionToken should exist")
                    .isTrue()
            }
        }
    }

    private fun confirmProductAndOptionDoNotExist(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
    ) {
        transactor.callReplicaReadOnly { session ->
            assertThat(ProductQueries.existsWithToken(session, productToken))
                .`as`("Product with token $productToken should not exist")
                .isFalse()

            if (productOptionToken != null) {
                assertThat(ProductOptionQueries.existsWithToken(session, productOptionToken))
                    .`as`("ProductOption with token $productOptionToken should not exist")
                    .isFalse()
            }
        }
    }
}
