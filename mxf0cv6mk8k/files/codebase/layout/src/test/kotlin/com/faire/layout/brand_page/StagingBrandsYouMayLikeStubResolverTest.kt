package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutBrandPageSettings.R2B_STAGING_BYML_STUB_ENABLED
import com.faire.search.SearchBrandsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val MAX_NUM_BRANDS = 20

@TagProductArea(ProductArea.R2B_REFERRALS)
internal class StagingBrandsYouMayLikeStubResolverTest {
    private val settings = mockk<Settings>()
    private val searchBrandsClient = mockk<SearchBrandsClient>()
    private val retailerToken = Token.generate<RETAILER>()
    private val brandPageToken = Token.generate<BRAND>()
    private val searchedBrandTokens = List(5) { Token.generate<BRAND>() }

    private fun resolver(envName: String): StagingBrandsYouMayLikeStubResolver = StagingBrandsYouMayLikeStubResolver(
        env = RealEnv(name = envName, infrastructureName = envName),
        settings = settings,
        searchBrandsClient = searchBrandsClient,
    )

    private fun stubSearchedBrands(requestedPageSize: Long) {
        every {
            searchBrandsClient.fetchBrands(
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = requestedPageSize),
                retailerToken = retailerToken,
            )
        } returns SearchBrandsClient.SearchBrandsResponse(
            brandTokens = searchedBrandTokens,
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = searchedBrandTokens.size.toLong(),
                pageCount = 1,
                totalResults = searchedBrandTokens.size.toLong(),
            ),
        )
    }

    @Test
    fun `returns the searched brands in staging when enabled`() {
        every { settings.get(retailerToken, R2B_STAGING_BYML_STUB_ENABLED) } returns true
        stubSearchedBrands(requestedPageSize = 21L)

        val result = resolver(Env.STAGING2).resolve(
            retailerToken = retailerToken,
            brandPageToken = brandPageToken,
            maxNumBrands = MAX_NUM_BRANDS,
        )

        assertThat(result).containsExactlyElementsOf(searchedBrandTokens)
    }

    @Test
    fun `drops the brand page brand and caps at the maximum`() {
        every { settings.get(retailerToken, R2B_STAGING_BYML_STUB_ENABLED) } returns true
        stubSearchedBrands(requestedPageSize = 4L)

        val result = resolver(Env.STAGING2).resolve(
            retailerToken = retailerToken,
            brandPageToken = searchedBrandTokens.first(),
            maxNumBrands = 3,
        )

        assertThat(result).containsExactlyElementsOf(searchedBrandTokens.drop(1).take(3))
    }

    @ParameterizedTest
    @ValueSource(strings = [Env.PRODUCTION, Env.PRERELEASE, Env.TOOLS2, Env.TEST])
    fun `ignores the setting outside staging`(envName: String) {
        every { settings.get(retailerToken, R2B_STAGING_BYML_STUB_ENABLED) } returns true

        val result = resolver(envName).resolve(
            retailerToken = retailerToken,
            brandPageToken = brandPageToken,
            maxNumBrands = MAX_NUM_BRANDS,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null in staging when disabled`() {
        every { settings.get(retailerToken, R2B_STAGING_BYML_STUB_ENABLED) } returns false

        val result = resolver(Env.STAGING2).resolve(
            retailerToken = retailerToken,
            brandPageToken = brandPageToken,
            maxNumBrands = MAX_NUM_BRANDS,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null in staging without a retailer`() {
        val result = resolver(Env.STAGING2).resolve(
            retailerToken = null,
            brandPageToken = brandPageToken,
            maxNumBrands = MAX_NUM_BRANDS,
        )

        assertThat(result).isNull()
    }
}
