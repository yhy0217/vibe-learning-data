package com.faire.carts.persistence

import com.faire.carts.StyleKeyCandidate
import com.faire.carts.StyleKeyDerivation
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.hibernate.sql.JoinType.LEFT_OUTER_JOIN

/**
 * Loads [StyleKeyCandidate]s straight from the session, for the update and validation paths.
 *
 * The retrieval path reads the same candidates from `CartsCartProductLoader`'s style key cache instead. Both
 * exist on purpose: a cache miss loads through its own read-only transaction, and these callers already hold
 * an open write session, so going through the cache would nest one transaction inside another.
 */
internal object StyleKeyCandidateQueries {
    /**
     * Candidates for the options carts holds. A requested token with no entry has no replicated option row,
     * which callers treat the same way as an option with no style attributes.
     */
    fun getByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, StyleKeyCandidate> {
        if (productOptionTokens.isEmpty()) return mapOf()

        return productOptionTokens
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                    join(productOptions.variations, LEFT_OUTER_JOIN)
                    addIn(productOptions.token, chunk)
                }.list()
            }
            .associate { dbProductOption ->
                dbProductOption.token to StyleKeyCandidate(
                    styleKey = StyleKeyDerivation.candidateKeyFor(dbProductOption.variations.toList()),
                )
            }
    }
}
