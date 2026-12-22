package com.faire.catalogs.persistence.tax.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * One row from the product-option-to-tax-code mapping CSV.
 * CSV is expected to be pre-processed with production product_option_token.
 * Used by the backfill and by any future automated ingestion.
 */
data class ProductOptionToTaxCodeMappingRow(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val recommendedAvataxCode: String,
)
