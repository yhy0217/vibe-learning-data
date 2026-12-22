package com.faire.layout.tiles

import com.faire.brand.restrictions.BrandRestrictions
import com.faire.brand.restrictions.fromLayoutRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.sortedByOrderIn
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.retailers.fromSessionInfo
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.brand_tiles.producers.LayoutBrandTileAdapter
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.product_restrictions.removeRestrictedProducts
import com.faire.product_restrictions.toRestrictedProductBrand
import com.faire.product_restrictions.toRestrictedProductContext
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandTile
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.restricted_products.RestrictedProductBrand
import com.faire.restricted_products.RestrictedProductContext
import com.faire.restricted_products.RestrictedProductRule
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.brands.BrandExclusionRule
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@OpenForTesting
internal class TileService @Inject constructor(
    private val impressionsRecorder: ImpressionsRecorder,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val layoutBrandTileAdapter: LayoutBrandTileAdapter,
    private val wireCache: WireCache,
    private val restrictedProductRuleFactory: RestrictedProductRule.Factory<*>,
    private val sessionDataProvider: SessionDataProvider,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    private val recommendableBrandsFilter: RecommendableBrandsFilter,
    private val retailerZipCodeProtector: RetailerZipCodeProtector,
) {

    fun fetchLeanProductTilesWithoutImpressionRecording(
        productTokens: List<String>,
        displayPage: ComponentDisplayPage,
        renderingConfig: LegacyRenderingConfig = LegacyRenderingConfig.NO_ELIGIBLE_BADGES,
        filterRestrictedProducts: Boolean = false,
        renderingConfigContext: RenderingConfigContext? = null,
        // Matched to [products] by position, so callers must pass debug info gathered for the same
        // candidate list they pass as [productTokens], in the same order.
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo? = null,
    ): ProductTileServiceResults {
        val tokens = productTokens.mapToSet { it.toToken<PRODUCT>() }
        val tileInput = if (filterRestrictedProducts) {
            filterRestrictedProducts(tokens)
        } else {
            TileInput(tokens = tokens.toList(), providedLayoutEntities = null)
        }
        val products = tileInput.tokens.map { token ->
            ProductForEnrichment(
                token = token,
                promotedBy = listOf(),
                isPromoted = false,
                impressionId = impressionsRecorder.generateImpressionId(),
            )
        }

        val tilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = products,
            renderingConfig = renderingConfig,
            renderingConfigContext = renderingConfigContext,
            retrievalAndRankingDebugInfo = retrievalAndRankingDebugInfo,
            displayPage = displayPage,
            providedLayoutEntities = tileInput.providedLayoutEntities,
        )

        val sortedTiles = tilesWithBrands.products[renderingConfig].orEmpty()
            // Maintain the input order
            .sortedByOrderIn(productTokens.distinct()) { it.product?.token }

        return ProductTileServiceResults(
            productTiles = sortedTiles,
            brands = tilesWithBrands.brands,
        )
    }

    private fun filterRestrictedProducts(tokens: Set<Token<PRODUCT>>): TileInput {
        if (tokens.isEmpty()) {
            return TileInput(
                tokens = listOf(),
                providedLayoutEntities = ProvidedLayoutEntities(products = listOf(), brands = listOf()),
            )
        }

        val productsByToken = wireCache.getProductsByTokens(tokens)
        val brandTokens = productsByToken.values.asSequence()
            .mapToSet { it.brandToken!!.toToken<BRAND>() }
        val brandsByToken = wireCache.getBrandsByTokens(brandTokens)
        val filteredProducts = restrictedProductRuleFactory.create(getRestrictedProductContext())
            .removeRestrictedProducts(
                products = productsByToken.values,
                minNumberOfProductsInclusive = 0,
                identifierName = this::class.simpleName!!,
                productBrandsByToken = brandsByToken.toRestrictedProductBrandsByToken(),
            )
            .toList()
        val skippedBrandTokens = brandsByToken.values.asSequence()
            .filter(::shouldSkipBrand)
            .mapToSet { it.token!!.toToken<BRAND>() }
        val filteredProductsByToken = filteredProducts.asSequence()
            .filterNot { it.brandToken!!.toToken<BRAND>() in skippedBrandTokens }
            .associateBy { it.token!!.toToken<PRODUCT>() }
        val filteredProductTokens = tokens.filter { token ->
            token in filteredProductsByToken
        }
        val filteredProductsInRequestOrder = filteredProductTokens.mapNotNull { filteredProductsByToken[it] }
        val filteredBrandTokens = filteredProductsInRequestOrder.asSequence()
            .mapToSet { it.brandToken!!.toToken<BRAND>() }

        return TileInput(
            tokens = filteredProductTokens,
            providedLayoutEntities = ProvidedLayoutEntities(
                products = filteredProductsInRequestOrder,
                brands = filteredBrandTokens.mapNotNull { brandsByToken[it] },
            ),
        )
    }

    private fun getRestrictedProductContext(): RestrictedProductContext {
        val sessionData = sessionDataProvider.get()
        val retailerSessionInfo = currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo

        return sessionData?.toRestrictedProductContext(
            userEmailAddress = retailerSessionInfo?.emailAddress,
            identityConfirmed = retailerSessionInfo?.identityConfirmed ?: false,
        ) ?: RestrictedProductContext(
            isIdentityConfirmed = false,
            emailAddress = null,
            retailerToken = null,
            brandToken = null,
            isAdmin = false,
            isEmployee = false,
            isRobotUser = false,
            isLoggedOutSession = true,
            editingAsBrandToken = null,
        )
    }

    private fun shouldSkipBrand(brand: LayoutBrand): Boolean {
        if (brand.active != true || brand.isInternal == true || brand.squaredImage == null) return true

        val currentSessionInfo = currentSessionInfoProvider.getIfInScope()
        val retailer = currentSessionInfo?.let { LayoutRetailer.fromSessionInfo(it) }
        val zipCodeProtectedBrands = sessionDataProvider.get()?.retailerToken
            ?.let { retailerZipCodeProtector.getBrands(it) }
            ?: setOf()

        return recommendableBrandsFilter.shouldHideBrand(
            brand = brand,
            zipCodeProtectedBrands = zipCodeProtectedBrands,
            brandExclusionRules = setOf<BrandExclusionRule>(),
            brandRestrictionsRetailer = retailer?.let { BrandRestrictions.BrandRestrictionsRetailer.fromLayoutRetailer(it) },
            allowBrandsWithBadScore = true,
        )
    }

    fun fetchBrandTilesWithoutImpressionRecording(
        brandTokens: List<Token<BRAND>>,
        containerStyle: BrandTile.ContainerStyle = BrandTile.ContainerStyle.DEFAULT,
        displayPage: ComponentDisplayPage,
    ): List<BrandTile> {
        // Note that the toSet() call here removes duplicates brands
        val tiles = layoutBrandTileAdapter.toBrandTiles(brandTokens.toSet(), containerStyle = containerStyle, displayPage = displayPage)
        val tilesWithImpressionIds = impressionsRecorder.populateImpressionIdsForBrandTiles(tiles.values)
        // Maintain the input order
        return tilesWithImpressionIds.sortedByOrderIn(brandTokens) { it.token?.toToken<Brand>() }
    }

    private data class TileInput(
        val tokens: List<Token<PRODUCT>>,
        val providedLayoutEntities: ProvidedLayoutEntities?,
    )
}

private fun Map<Token<BRAND>, LayoutBrand>.toRestrictedProductBrandsByToken(): Map<String, RestrictedProductBrand> =
    entries.associate { it.key.id to it.value.toRestrictedProductBrand() }
