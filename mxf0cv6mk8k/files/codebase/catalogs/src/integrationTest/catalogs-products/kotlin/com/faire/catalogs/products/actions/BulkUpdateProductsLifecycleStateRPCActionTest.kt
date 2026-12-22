package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest.ProductLifecycleStateUpdate
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductTokenAndStates
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BulkUpdateProductsLifecycleStateRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `passing null values in the request throws`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        // productToken cannot be null
        assertThatThrownBy {
            catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
                request = BulkUpdateProductLifecycleStateRequest(
                    updates = listOf(
                        ProductLifecycleStateUpdate(productToken = null, lifecycleState = UNPUBLISHED),
                    ),
                ),
            )
        }.isGrpcInvalidArgument("productToken cannot be null")

        // lifecycleState cannot be null
        assertThatThrownBy {
            catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
                request = BulkUpdateProductLifecycleStateRequest(
                    updates = listOf(
                        ProductLifecycleStateUpdate(productToken = product1.token!!, lifecycleState = null),
                    ),
                ),
            )
        }.isGrpcInvalidArgument("lifecycleState cannot be null")

        // every update should have non-null productToken and lifecycleState
        assertThatThrownBy {
            catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
                request = BulkUpdateProductLifecycleStateRequest(
                    updates = listOf(
                        ProductLifecycleStateUpdate(productToken = product1.token!!, lifecycleState = UNPUBLISHED),
                        ProductLifecycleStateUpdate(productToken = product2.token!!, lifecycleState = null),
                    ),
                ),
            )
        }.isGrpcInvalidArgument("lifecycleState cannot be null")
    }

    @Test
    fun `able to UNPUBLISH products`() {
        val publishedProduct = productBuilderProvider.get().build(brand)
        val draftProduct = productBuilderProvider.get().setLifecycleState(DRAFT).build(brand)
        val productTokens = listOf(publishedProduct.token!!, draftProduct.token!!)
        val request = BulkUpdateProductLifecycleStateRequest(
            updates = productTokens.map {
                ProductLifecycleStateUpdate(it, UNPUBLISHED)
            },
        )

        catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(request)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = productTokens.mapToSet { it.toToken<PRODUCT>() },
                ),
            ).extracting<Product.LifecycleState> { it.lifecycleState }.containsOnly(UNPUBLISHED)
        }
    }

    @Test
    fun `able to SOFT_DELETE products`() {
        val publishedProduct = productBuilderProvider.get().build(brand)
        val draftProduct = productBuilderProvider.get().setLifecycleState(DRAFT).build(brand)
        val productTokens = listOf(publishedProduct.token!!, draftProduct.token!!)
        val request = BulkUpdateProductLifecycleStateRequest(
            updates = productTokens.map {
                ProductLifecycleStateUpdate(it, SOFT_DELETED)
            },
        )

        catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(request)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = productTokens.mapToSet { it.toToken<PRODUCT>() },
                ),
            ).extracting<Product.LifecycleState> { it.lifecycleState }.containsOnly(SOFT_DELETED)
        }
    }

    @Test
    fun `able to set different lifecycle states`() {
        val draftProduct = productBuilderProvider.get().setLifecycleState(DRAFT).build(brand)
        val publishedProduct = productBuilderProvider.get().build(brand)
        val unpublishedProduct = productBuilderProvider.get().setLifecycleState(PUBLISHED).build(brand)

        /**
         * We cannot create a product in the UNPUBLISHED state. If we do, the existing logic to PUBLISH such a product
         * doesn't work. So here we first create the product in the PUBLISHED state, then UNPUBLISH it. Then we try to
         * PUBLISH it.
         */
        catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
            request = BulkUpdateProductLifecycleStateRequest(
                updates = listOf(ProductLifecycleStateUpdate(unpublishedProduct.token!!, UNPUBLISHED)),
            ),
        )

        val request = BulkUpdateProductLifecycleStateRequest(
            updates = listOf(
                ProductLifecycleStateUpdate(draftProduct.token!!, SOFT_DELETED),
                ProductLifecycleStateUpdate(publishedProduct.token!!, UNPUBLISHED),
                ProductLifecycleStateUpdate(unpublishedProduct.token!!, PUBLISHED),
            ),
        )

        catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(request)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = setOf(draftProduct.token!!.toToken()),
                ).first().lifecycleState,
            ).isEqualTo(SOFT_DELETED)

            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = setOf(publishedProduct.token!!.toToken()),
                ).first().lifecycleState,
            ).isEqualTo(UNPUBLISHED)

            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = setOf(unpublishedProduct.token!!.toToken()),
                ).first().lifecycleState,
            ).isEqualTo(PUBLISHED)
        }

        // Try UNPUBLISHED -> DRAFT
        catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
            request = BulkUpdateProductLifecycleStateRequest(
                updates = listOf(ProductLifecycleStateUpdate(publishedProduct.token!!, DRAFT)),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = setOf(publishedProduct.token!!.toToken()),
                ).first().lifecycleState,
            ).isEqualTo(DRAFT)
        }
    }

    @Test
    fun `returns an error for a product that cannot be published`() {
        val prohibitedProduct = productBuilderProvider.get().build(brand)
        val publishableProduct = productBuilderProvider.get().build(brand)
        val productTokens = listOf(prohibitedProduct.token!!, publishableProduct.token!!)
        catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
            request = BulkUpdateProductLifecycleStateRequest(
                updates = productTokens.map { ProductLifecycleStateUpdate(it, UNPUBLISHED) },
            ),
        )
        serviceEventFixture.createInternalProductReview(
            productToken = prohibitedProduct.token!!.toToken(),
            state = InternalProductReview.State.DENIED_SAFETY,
            resolutionAction = InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN,
        )

        val response = catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
            request = BulkUpdateProductLifecycleStateRequest(
                updates = productTokens.map { ProductLifecycleStateUpdate(it, PUBLISHED) },
            ),
        )

        assertThat(response.errorsByProductToken).containsOnlyKeys(prohibitedProduct.token!!)
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = setOf(prohibitedProduct.token!!.toToken()),
                ).first().lifecycleState,
            ).isEqualTo(UNPUBLISHED)

            assertThat(
                getProductTokensWithStateAndLifecycleState(
                    session = session,
                    productTokens = setOf(publishableProduct.token!!.toToken()),
                ).first().lifecycleState,
            ).isEqualTo(PUBLISHED)
        }
    }

    private fun getProductTokensWithStateAndLifecycleState(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<ProductTokenAndStates> {
        return ProductQueries.findByTokens(session, productTokens)
            .map { dbProduct ->
                ProductTokenAndStates(
                    token = dbProduct.token,
                    saleState = dbProduct.states.state,
                    lifecycleState = dbProduct.states.lifecycleState,
                    backorderedUntilDate = dbProduct.states.backorderedUntilDate,
                )
            }
    }
}
