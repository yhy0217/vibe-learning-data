package com.faire.catalogs.brand.service

import com.faire.brand.BrandsBatchJobProcessor
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsBrandTokenFetcher @Inject internal constructor(
    private val env: Env,
) : BrandsBatchJobProcessor.BrandTokenFetcher {
    override fun findNextTokensByPreviousToken(
        session: ReadSession,
        previousToken: Token<BRAND>?,
        fetchBrandsMode: BrandsBatchJobProcessor.Companion.FetchBrandsMode,
        batchSize: Int,
    ): List<Token<BRAND>> {
        val previousCursorBrandId = previousToken?.let { BrandQueries.findIdByToken(session, it) }
        return BrandQueries.cursorBasedFindBrandTokens(
            session = session,
            previousCursorBrandId = previousCursorBrandId,
            ignoreTestBrands = env.isStagingOrPrerelease,
            batchSize = batchSize,
            fetchBrandsMode = fetchBrandsMode,
        )
    }
}
