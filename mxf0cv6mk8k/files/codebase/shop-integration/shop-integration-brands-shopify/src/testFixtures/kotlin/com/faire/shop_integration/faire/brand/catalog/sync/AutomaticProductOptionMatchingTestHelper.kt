package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.getProductByName
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import com.graphql.client.shopify.generated.createproduct.Product as CreateProductGraphQLProduct

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class AutomaticProductOptionMatchingTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyClient: FakeShopifyClient,
    private val clock: TestClock,
    private val serviceEventFixture: ServiceEventFixture,
    private val constructedProductLoader: ReplicationBasedProductBuilder.ConstructedProductLoader,
) : ResettableFake {
    private val nextProductId = AtomicLong(1)

    override fun reset() {
        nextProductId.set(1)
    }

    fun assertProductOptionMatched(
        posLinkId: Id<DbPosLink>,
        brandLinkId: Id<DbBrandLink>,
        faireProduct: Product,
        shopifyProduct: CreateProductGraphQLProduct,
    ) = assertProductOptionMatched(posLinkId, brandLinkId, faireProduct.token!!, shopifyProduct)

    private fun assertProductOptionMatched(
        posLinkId: Id<DbPosLink>,
        brandLinkId: Id<DbBrandLink>,
        faireProductToken: String,
        shopifyProduct: CreateProductGraphQLProduct,
    ) {
        val shopifyProductExternalId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id)

        transactor.callPrimaryReadOnly { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(
                session = session,
                token = faireProductToken,
            )

            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = posLinkId,
                externalId = shopifyProductExternalId,
            )

            val dbBrandProductOptionMatch =
                BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
                    session = session,
                    brandLinkId = brandLinkId,
                    faireOptionToken = dbFaireProduct.options.first().token,
                )

            assertThat(dbBrandProductOptionMatch).isNotNull()
            assertThat(dbBrandProductOptionMatch!!.match_status).isEqualTo(MatchStatus.MATCHED)
            assertThat(dbBrandProductOptionMatch.pos_product_option!!.id).isEqualTo(dbPosProduct.options.first().id)
            assertThat(dbBrandProductOptionMatch.match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION)
        }
    }

    fun assertPosProductOptionWasNotMatched(
        brandLinkId: Id<DbBrandLink>,
        shopifyProduct: CreateProductGraphQLProduct,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = dbBrandLink.pos_link.id,
                externalId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id),
            )

            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.getMatchForPosProductOption(
                session = session,
                brandLinkId = brandLinkId,
                posProductOptionId = dbPosProduct.options.first().id,
            )

            assertThat(dbBrandProductOptionMatch).isNull()
        }
    }

    fun assertFaireProductOptionWasNotMatched(
        brandLinkId: Id<DbBrandLink>,
        faireProduct: Product,
    ) = assertFaireProductOptionWasNotMatched(brandLinkId, faireProduct.token!!)

    private fun assertFaireProductOptionWasNotMatched(
        brandLinkId: Id<DbBrandLink>,
        faireProductToken: String,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(
                session = session,
                token = faireProductToken,
            )

            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
                session = session,
                brandLinkId = brandLinkId,
                faireOptionToken = dbFaireProduct.options.first().token,
            )

            assertThat(dbBrandProductOptionMatch).isNotNull()
            assertThat(dbBrandProductOptionMatch!!.match_status).isNotEqualTo(MatchStatus.MATCHED)
        }
    }

    /**
     * Creates a product pair (Shopify <-> Faire) with a configurable number of matched options.
     * When more than 1 variant is requested, variants are added incrementally one at a time via
     * the update flow. This avoids race conditions where the Hibernate listener
     * (BrandPosProductOptionImportHibernateListener) fires during multi-variant product creation
     * and imports options before the original flow has finished creating them.
     * Note that this bug ONLY exists in tests, because in real environments, all options
     * will have been created by the time any option events are received, since it is atomic.
     */
    fun seedMatchedProductPair(
        brandsPosTester: BrandsPosTester,
        numberOfVariants: Long = 1,
        numberOfUnmatchedVariants: Long = 0,
        shopifyProductMutator: (ShopifyProduct) -> ShopifyProduct = { it },
        runBeforeFaireProductCreation: (ShopifyProduct) -> Unit = {},
    ): SeededMatchedProductResult {
        val (shopifyProduct, importToken) = importMatchedShopifyProduct(
            brandsPosTester,
            numberOfVariants,
            shopifyProductMutator,
            runBeforeFaireProductCreation,
        )

        var faireProduct = loadProductByName(brandsPosTester.brandToken, shopifyProduct.title!!)

        for (variant in shopifyProduct.variants) {
            val faireProductOption = faireProduct.options.single { it.variations.single().value_ == variant.option1 }

            assertThatOptionsAreMatched(
                brandsPosTester.getBrandLinkId(),
                faireProductOption,
                variant,
            )
        }

        repeat(numberOfUnmatchedVariants.toInt()) { i ->
            val (_, updatedFaireProduct) = addNewUnmatchedOptionsToProducts(
                brandsPosTester,
                shopifyProduct,
                faireProduct,
                "Unmatched Option $i",
            )

            faireProduct = updatedFaireProduct
        }

        return SeededMatchedProductResult(shopifyProduct, faireProduct, importToken)
    }

    private fun importMatchedShopifyProduct(
        brandsPosTester: BrandsPosTester,
        numberOfVariants: Long,
        shopifyProductMutator: (ShopifyProduct) -> ShopifyProduct,
        runBeforeFaireProductCreation: (ShopifyProduct) -> Unit,
    ): Pair<ShopifyProduct, String> {
        val productIndex = nextProductId.incrementAndGet()
        var shopifyProduct = shopifyClient.addProduct(
            shopifyProductMutator(
                TestShopifyProducts.buildValidShopifyProduct(
                    productId = productIndex,
                    numberOfVariants = 1,
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runShopifyProductPullTasks()

        runBeforeFaireProductCreation(shopifyProduct)

        val import = brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = ProductCreationLifecycleState.PUBLISHED,
            ),
        )

        for (i in 2..numberOfVariants) {
            val optionValue = "Color $productIndex - $i"
            shopifyProduct = addNewOptionToShopifyProduct(
                shopifyProduct,
                optionValue,
                null,
            )

            clock.advance(1, TimeUnit.DAYS)
            brandsPosTester.runShopifyProductPullTasks()
        }

        return shopifyProduct to import.token!!
    }

    private fun loadProductByName(brandToken: Token<BRAND>, productName: String): Product {
        return constructedProductLoader.loadProduct(serviceEventFixture.getProductByName(brandToken, productName).token)
    }

    fun addNewUnmatchedOptionsToProducts(
        brandsPosTester: BrandsPosTester,
        shopifyProduct: ShopifyProduct,
        faireProduct: Product,
        newOptionValue: String,
    ): Pair<ShopifyProduct, Product> {
        return addNewUnmatchedOptionsToProducts(brandsPosTester, newOptionValue) {
            addNewOptionToShopifyProduct(shopifyProduct, newOptionValue, null) to
                addNewOptionToFaireProduct(faireProduct, newOptionValue, brandToken = brandsPosTester.brandToken)
        }
    }

    private fun <T> addNewUnmatchedOptionsToProducts(
        brandsPosTester: BrandsPosTester,
        newOptionValue: String,
        addOptions: () -> Pair<ShopifyProduct, T>,
    ): Pair<ShopifyProduct, T> {
        val currentAutomaticMatchingPreference = brandsPosTester.getBrandSettings().automatic_sku_matching
        brandsPosTester.toggleAutomaticProductMatching(false)
        val (updatedShopifyProduct, updatedFaireProduct) = addOptions()

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()

        val newShopifyProductOption = updatedShopifyProduct.variants.single { it.option1 == newOptionValue }
        assertThatPosProductOptionIsNotMatched(brandsPosTester.getBrandLinkId(), newShopifyProductOption)

        if (currentAutomaticMatchingPreference == true) {
            // brand preference update triggers automatic product matching, so we need to update the brand link directly
            // to avoid matching the option
            toggleOnAutomaticProductMatchingWithoutTriggers(brandsPosTester.getBrandLinkId())
        }

        return updatedShopifyProduct to updatedFaireProduct
    }

    fun addNewOptionToShopifyProduct(
        shopifyProduct: ShopifyProduct,
        newOptionValue: String,
        newOptionSKU: String? = null,
    ): ShopifyProduct {
        return shopifyClient.updateProduct(
            shopifyProduct.copy(
                options = listOf(
                    shopifyProduct.options.single().let { option ->
                        option.copy(
                            values = option.values + newOptionValue,
                        )
                    },
                ),
                variants = shopifyProduct.variants + listOf(
                    ShopifyProductVariant(
                        option1 = newOptionValue,
                        sku = newOptionSKU,
                        price = "100",
                    ),
                ),
            ),
        )
    }

    fun addNewOptionToFaireProduct(
        faireProduct: Product,
        variationValue: String,
        sku: String? = null,
        brandToken: Token<BRAND>,
    ): Product {
        val productToken = faireProduct.token!!.toToken<PRODUCT>()
        val optionEvent = serviceEventFixture.createProductOption(
            name = variationValue,
            productToken = productToken,
            brandToken = brandToken,
            lifecycleState = PUBLISHED,
            prices = listOf(),
            measurements = Measurements(),
            brandCode = sku,
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(
                    name = faireProduct.options.first().variations.single().name!!,
                    value = variationValue,
                ),
            ),
        )
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = optionEvent.token,
            onHandQuantity = InventoryQuantity.Untracked,
        )
        return constructedProductLoader.loadProduct(productToken)
    }

    fun assertThatOptionsAreMatched(
        brandLinkId: Id<DbBrandLink>,
        faireProductOption: ProductOption,
        shopifyProductOption: ShopifyProductVariant,
        matchSource: BrandMatchSource? = null,
    ) = assertThatOptionsAreMatched(brandLinkId, faireProductOption.token!!, shopifyProductOption, matchSource)

    private fun assertThatOptionsAreMatched(
        brandLinkId: Id<DbBrandLink>,
        faireProductOptionToken: String,
        shopifyProductOption: ShopifyProductVariant,
        matchSource: BrandMatchSource?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandLinkId,
                faireProductOptionToken.toToken(),
            )

            with(dbProductOptionMatch) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOptionToken)
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyProductOption.id.toString())
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)

                if (matchSource != null) {
                    assertThat(match_source).isEqualTo(matchSource)
                }
            }
        }
    }

    fun assertThatPosProductOptionIsNotMatched(
        brandLinkId: Id<DbBrandLink>,
        shopifyProductOption: ShopifyProductVariant,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbMatches = BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session,
                brandLinkId,
                posOptionExternalIds = listOf(shopifyProductOption.id.toString()),
            )

            assertThat(dbMatches).allSatisfy { dbMatch ->
                assertThat(dbMatch.match_status).isNotEqualTo(MatchStatus.MATCHED)
            }
        }
    }

    fun assertThatFaireProductOptionIsNotMatched(
        brandLinkId: Id<DbBrandLink>,
        faireProductOptionToken: Token<PRODUCT_OPTION>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbMatch = BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
                session,
                brandLinkId,
                faireProductOptionToken,
            )

            if (dbMatch != null) {
                assertThat(dbMatch.match_status).isNotEqualTo(MatchStatus.MATCHED)
            }
        }
    }

    private fun toggleOnAutomaticProductMatchingWithoutTriggers(brandLinkId: Id<DbBrandLink>) {
        transactor.callPrimary { session ->
            session.withoutIndexChecking {
                val dbBrandLink = session.load(brandLinkId)
                dbBrandLink.enableAutomaticProductMatching()
                session.update(dbBrandLink)
            }
        }
    }
}

internal data class SeededMatchedProductResult(
    val shopifyProduct: ShopifyProduct,
    val faireProduct: Product,
    val importToken: String = "",
)
