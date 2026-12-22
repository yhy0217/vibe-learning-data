package com.faire.shop_integration.faire.brand.sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductVariation
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.IGNORED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosProductPersistor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
class ShopifyProductSyncTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: TestClock,
    private val shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor,
    private val brandFaireInternalClient: FakeBrandFaireInternalClient,
    private val productBuilderProvider: Provider<ProductBuilder>,
) {
    fun setupCrossMatchedProduct(
        brandsPosTester: BrandsPosTester,
        shopifyProduct: ShopifyProduct,
        ignoreFirstMatch: Boolean = false,
    ) {
        clock.advance(1L, TimeUnit.MINUTES)
        val updatedVariants = shopifyProduct.variants.take(1) + ShopifyProductVariant(
            id = 101,
            updatedAt = clock.currentInstant().toString(),
            option1 = "Variant Title 101",
            weight = 1.0,
            weightUnit = "lb",
        )
        val updatedProduct = shopifyProduct.copy(
            id = 123,
            updatedAt = clock.currentInstant().toString(),
            variants = updatedVariants,
            options = listOf(
                shopifyProduct.options.single().copy(
                    values = updatedVariants.mapNotNull { it.option1 },
                ),
            ),
        )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbPosProduct = PosProductQueries.singleByExternalId(session, dbPosLink.id, shopifyProduct.id.toString())
            shopifyDbPosProductPersistor.updateProduct(
                session = session,
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                shopifyProduct = updatedProduct,
                useCompareAtPriceIfMeetsCriteria = true,
                shouldUndeleteProduct = false,
            )
        }

        val newFaireProduct = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
                brandCode = "0",
            ) { lifecycleState = LifecycleState.UNPUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            newFaireProduct.options.single().token!!.toToken(),
            updatedVariants[1].id!!.toString(),

            releaseConflictingMatches = true,
        )

        if (ignoreFirstMatch) {
            transactor.callPrimary { session ->
                val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                    session = session,
                    posLinkToken = brandsPosTester.posLinkToken!!,
                )
                val matchToIgnore = BrandProductOptionMatchQueries.findByBrandLinkId(session, dbBrandLink!!.id).firstOrNull()
                matchToIgnore!!.ignoreMatch()
                session.save(matchToIgnore)
            }
        }
    }

    fun setupReverseCrossMatchedProduct(
        brandsPosTester: BrandsPosTester,
        shopifyProduct: ShopifyProduct,
    ) {
        // First, unmatch all existing product options
        unmatchAllProductOptions(brandsPosTester.posLinkToken!!)

        // Create a new Faire product with 2 options to enable reverse cross-matching
        val newFaireProduct = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
                brandCode = "FIRST-OPTION",
            ) { lifecycleState = LifecycleState.UNPUBLISHED }
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "B")),
                brandCode = "SECOND-OPTION",
            ) { lifecycleState = LifecycleState.UNPUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        // Match the first option to the original POS product's variant
        brandsPosTester.matchSingle(
            newFaireProduct.options[0].token!!.toToken(),
            shopifyProduct.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )

        // Create a second POS product with a different product ID
        clock.advance(1L, TimeUnit.MINUTES)
        val secondShopifyProduct = shopifyProduct.copy(
            id = 456, // Different product ID from original
            updatedAt = clock.currentInstant().toString(),
            variants = listOf(
                ShopifyProductVariant(
                    id = 789, // Different variant ID
                    updatedAt = clock.currentInstant().toString(),
                    option1 = "Second Product Variant",
                    sku = "SKU-789",
                    weight = 1.0,
                    weightUnit = "lb",
                ),
            ),
            options = listOf(
                shopifyProduct.options.single().copy(
                    values = listOf("Second Product Variant"),
                ),
            ),
        )

        // Add the second POS product to the database
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            shopifyDbPosProductPersistor.createProduct(
                session = session,
                dbPosLink = dbPosLink,
                shopifyProduct = secondShopifyProduct,
                useCompareAtPriceIfMeetsCriteria = true,
            )
        }

        // Match the SECOND option from the SAME Faire product to the second POS product's variant
        // This creates a scenario where one Faire product is matched to two different POS products
        brandsPosTester.matchSingle(
            newFaireProduct.options[1].token!!.toToken(),
            secondShopifyProduct.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )
    }

    fun unmatchAllProductOptions(
        posLinkToken: Token<RETAILER_POS_LINK>,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            val dbProductOptionMatches = BrandProductOptionMatchQueries.findInMatchStatuses(
                session = session,
                brandLinkId = dbBrandLink.id,
                matchStatuses = setOf(MATCHED),
            )

            dbProductOptionMatches.map { dbMatch ->
                dbMatch.ignoreMatch()
                session.update(dbMatch)
            }
        }
    }

    fun rematchProductOptions(
        posLinkToken: Token<RETAILER_POS_LINK>,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            val dbProductOptionMatches = BrandProductOptionMatchQueries.findInMatchStatuses(
                session = session,
                brandLinkId = dbBrandLink.id,
                matchStatuses = setOf(IGNORED),
            )

            dbProductOptionMatches.map { dbMatch ->
                dbMatch.unIgnoreMatch()
                session.update(dbMatch)
            }
        }
    }
}
