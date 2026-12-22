package com.faire.catalogs.products.service

import com.faire.common.ProductTaxProfileData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.Product
import com.faire.proto.data.TaxConfiguration

/**
 * Defines functions for managing tax profiles.
 */
interface ProductTaxProfileManager {
    fun getTaxConfigurationForProduct(product: Product): TaxConfiguration?

    fun getTaxProfilesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData>

    fun setProductTaxProfile(productToken: Token<PRODUCT>, taxConfiguration: TaxConfiguration)

    /**
     * Writes the product's current tax configuration to all of its options, e.g. after an update adds options.
     * Unlike [setProductTaxProfile], a country tax treatment already stored on the product skips the brand
     * eligibility checks, so a lapsed registration doesn't fail an update that isn't changing tax.
     */
    fun reapplyProductTaxProfile(productToken: Token<PRODUCT>, taxConfiguration: TaxConfiguration)

    fun clearProductTaxProfile(productToken: Token<PRODUCT>)

    /**
     * Sets the product tax profile and returns the configuration that was set.
     *
     * This method guarantees read-your-writes consistency by returning the configuration
     * that was just persisted, avoiding potential issues with replica lag or cache staleness.
     *
     * Use this method when you need the tax configuration immediately after setting it
     * (e.g., in API responses).
     *
     * @param productToken The product token
     * @param taxConfiguration The tax configuration to set
     * @return The tax configuration that was successfully persisted
     */
    fun setAndGetProductTaxProfile(
        productToken: Token<PRODUCT>,
        taxConfiguration: TaxConfiguration,
    ): TaxConfiguration
}
