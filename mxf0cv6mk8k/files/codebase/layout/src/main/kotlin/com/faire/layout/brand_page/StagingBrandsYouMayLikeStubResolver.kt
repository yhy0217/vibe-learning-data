package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.Env
import com.faire.layout.LayoutBrandPageSettings.R2B_STAGING_BYML_STUB_ENABLED
import com.faire.search.SearchBrandsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StagingBrandsYouMayLikeStubResolver @Inject constructor(
    private val env: Env,
    private val settings: Settings,
    private val searchBrandsClient: SearchBrandsClient,
) {
    fun resolve(
        retailerToken: Token<RETAILER>?,
        brandPageToken: Token<BRAND>,
        maxNumBrands: Int,
    ): List<Token<BRAND>>? {
        if (!env.isStagingOnly || retailerToken == null) return null
        if (!settings.get(retailerToken, R2B_STAGING_BYML_STUB_ENABLED)) return null
        return searchBrandsClient.fetchBrands(
            paginationData = RequestPaginationData(
                pageNumber = 1L,
                pageSize = maxNumBrands + 1L,
            ),
            retailerToken = retailerToken,
        ).brandTokens
            .filter { it != brandPageToken }
            .take(maxNumBrands)
    }
}
