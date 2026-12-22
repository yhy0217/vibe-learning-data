package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.retailers.internal_service.InternalProduct
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class MarkGhostMatchesAsFaireDeletedBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `recomputes ghost matches whose Faire product was soft-deleted to DELETED_FROM_FAIRE`() {
        val faireOptionToken = createMatchedProductAndGetOptionToken()
        softDeleteFaireProductReplicaWithoutTouchingMatch(faireOptionToken)

        // Precondition: the match is a "ghost" — still MATCHED even though the Faire product is soft-deleted.
        assertThat(matchStatusFor(faireOptionToken)).isEqualTo(MatchStatus.MATCHED)

        backfila.runBackfill<MarkGhostMatchesAsFaireDeletedBackfill>()

        assertThat(matchStatusFor(faireOptionToken)).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
    }

    @Test
    fun `dry run does not change the match status`() {
        val faireOptionToken = createMatchedProductAndGetOptionToken()
        softDeleteFaireProductReplicaWithoutTouchingMatch(faireOptionToken)

        backfila.runBackfill<MarkGhostMatchesAsFaireDeletedBackfill>(dryRun = true)

        assertThat(matchStatusFor(faireOptionToken)).isEqualTo(MatchStatus.MATCHED)
    }

    private fun createMatchedProductAndGetOptionToken(): Token<PRODUCT_OPTION> {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))
        shopifyIntegrationTester.runPullTasks()
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(productSelectionType = ALL_PRODUCTS, productCreationLifecycleState = DRAFT),
        )

        val faireProduct: InternalProduct =
            brandFaireInternalClient.getAllProducts(requestedBrandToken = brandsPosTester.brandToken.id).single()
        return faireProduct.options.single().token!!.toToken()
    }

    /**
     * Simulates a historical ghost: the Faire product/option replica is soft-deleted directly, without going through
     * the event consumer that would otherwise recompute the match. This reproduces deletions that happened before
     * that consumer existed.
     */
    private fun softDeleteFaireProductReplicaWithoutTouchingMatch(faireOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(
                session,
                BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
                    session = session,
                    brandLinkId = brandsPosTester.getBrandLinkId(),
                    faireOptionToken = faireOptionToken,
                )!!.faire_product_option.productToken,
            )
            dbFaireProduct.options.forEach { option ->
                option.lifecycle_state2 = SOFT_DELETED
                session.update(option)
            }
            dbFaireProduct.lifecycle_state2 = SOFT_DELETED
            session.update(dbFaireProduct)
        }
    }

    private fun matchStatusFor(faireOptionToken: Token<PRODUCT_OPTION>): MatchStatus {
        return transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireOptionToken,
            )!!.match_status
        }
    }
}
