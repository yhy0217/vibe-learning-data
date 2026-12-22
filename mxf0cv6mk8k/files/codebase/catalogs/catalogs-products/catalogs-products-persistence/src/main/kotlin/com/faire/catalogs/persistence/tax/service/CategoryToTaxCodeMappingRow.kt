package com.faire.catalogs.persistence.tax.service

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE

/**
 * One row from the category-to-tax-code mapping CSV.
 * CSV is expected to be pre-processed with production taxonomy_token.
 * Used by the backfill and by any future automated ingestion.
 */
data class CategoryToTaxCodeMappingRow(
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    val recommendedAvataxCode: String,
)
