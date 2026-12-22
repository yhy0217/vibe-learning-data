package com.faire.layout.category_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.events.DataFetchIdentifiers
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.BrandsCatNavClient
import com.faire.search.BrandsCatNavClient.BrandsCatNavResponse
import com.faire.search.ProductsCatNavClient
import com.faire.search.ProductsCatNavClient.ProductsCatNavResponse
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SupportedCatNavFilterKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import misk.scope.ActionScoped
import misk.scope.ActionScopedProvider
import java.util.concurrent.ConcurrentHashMap

@Singleton
class CatNavSearchMemoizer @Inject internal constructor(
    private val productsCatNavClient: ProductsCatNavClient,
    private val brandsCatNavClient: BrandsCatNavClient,
    private val actionScope: ActionScope,
    private val actionScopedMemo: ActionScoped<CatNavSearchMemo>,
) {
    fun searchProducts(
        categoryPathIdentifier: String,
        retailerToken: Token<RETAILER>,
        paginationData: RequestPaginationData,
        filterKeys: List<SupportedCatNavFilterKey>,
        includeAdResults: Boolean,
        returnRetrievalAndRankingDebugInfo: Boolean,
        returnSettingsToAssignOnGridView: Boolean,
        productContainerDefinition: ProductContainerDefinition,
        dataFetchIdentifiers: DataFetchIdentifiers? = null,
    ): ProductsCatNavResponse {
        val search = {
            productsCatNavClient.search(
                categoryPathIdentifier = categoryPathIdentifier,
                retailerToken = retailerToken,
                paginationData = paginationData,
                filterKeys = filterKeys,
                includeAdResults = includeAdResults,
                returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
                returnSettingsToAssignOnGridView = returnSettingsToAssignOnGridView,
                productContainerDefinition = productContainerDefinition,
                dataFetchIdentifiers = dataFetchIdentifiers,
            )
        }
        if (!actionScope.inScope()) return search()

        val key = ProductsCatNavSearchKey(
            categoryPathIdentifier = categoryPathIdentifier,
            retailerToken = retailerToken,
            paginationData = paginationData,
            filterKeys = filterKeys.map { it.filterKey },
            includeAdResults = includeAdResults,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            returnSettingsToAssignOnGridView = returnSettingsToAssignOnGridView,
            productContainerDefinition = productContainerDefinition,
        )
        return actionScopedMemo.get().products.computeIfAbsent(key) { lazy(search) }.value
    }

    fun searchBrands(
        categoryPathIdentifier: String,
        retailerToken: Token<RETAILER>,
        paginationData: RequestPaginationData,
        filterKeys: List<String>,
        dataFetchIdentifiers: DataFetchIdentifiers? = null,
    ): BrandsCatNavResponse {
        val search = {
            brandsCatNavClient.search(
                categoryPathIdentifier = categoryPathIdentifier,
                retailerToken = retailerToken,
                paginationData = paginationData,
                filterKeys = filterKeys,
                dataFetchIdentifiers = dataFetchIdentifiers,
            )
        }
        if (!actionScope.inScope()) return search()

        val key = BrandsCatNavSearchKey(
            categoryPathIdentifier = categoryPathIdentifier,
            retailerToken = retailerToken,
            paginationData = paginationData,
            filterKeys = filterKeys,
        )
        return actionScopedMemo.get().brands.computeIfAbsent(key) { lazy(search) }.value
    }
}

class CatNavSearchMemo internal constructor() {
    internal val products = ConcurrentHashMap<ProductsCatNavSearchKey, Lazy<ProductsCatNavResponse>>()
    internal val brands = ConcurrentHashMap<BrandsCatNavSearchKey, Lazy<BrandsCatNavResponse>>()
}

@Singleton
internal class CatNavSearchMemoProvider @Inject constructor() : ActionScopedProvider<CatNavSearchMemo> {
    override fun get(): CatNavSearchMemo = CatNavSearchMemo()
}

internal data class ProductsCatNavSearchKey(
    val categoryPathIdentifier: String,
    val retailerToken: Token<RETAILER>,
    val paginationData: RequestPaginationData,
    val filterKeys: List<String>,
    val includeAdResults: Boolean,
    val returnRetrievalAndRankingDebugInfo: Boolean,
    val returnSettingsToAssignOnGridView: Boolean,
    val productContainerDefinition: ProductContainerDefinition,
)

internal data class BrandsCatNavSearchKey(
    val categoryPathIdentifier: String,
    val retailerToken: Token<RETAILER>,
    val paginationData: RequestPaginationData,
    val filterKeys: List<String>,
)
