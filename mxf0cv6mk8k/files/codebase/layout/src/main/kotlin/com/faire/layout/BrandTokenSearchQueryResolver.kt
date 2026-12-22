package com.faire.layout

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.layout.persistence.BrandQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandTokenSearchQueryResolver @Inject constructor(
    private val transactor: Transactor,
) {
    fun getQuery(brandToken: String): String {
        requireRequest(brandToken.isValidTokenOf(BRAND)) { "Invalid brandToken" }
        val token = brandToken.toToken<BRAND>()
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.findByTokenOrNull(session, token)?.name
        } ?: throw notFound(token)
    }
}
