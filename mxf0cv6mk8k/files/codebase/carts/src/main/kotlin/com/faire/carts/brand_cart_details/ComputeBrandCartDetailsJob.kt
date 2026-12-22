package com.faire.carts.brand_cart_details

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.MqJob

/**
 * Interface for jobs that compute brand cart details for a specific retailer's brands.
 *
 * Two concrete implementations exist to separate retailer-initiated and system-initiated work
 * into independent SQS queues.
 */
internal interface ComputeBrandCartDetailsJob : MqJob {
    val retailerToken: Token<RETAILER>
    val brandTokens: Set<Token<BRAND>>
    val recordDiscrepancies: Boolean
}

internal data class RetailerComputeBrandCartDetailsJob(
    override val retailerToken: Token<RETAILER>,
    override val brandTokens: Set<Token<BRAND>>,
    override val recordDiscrepancies: Boolean = false,
) : ComputeBrandCartDetailsJob

internal data class SystemComputeBrandCartDetailsJob(
    override val retailerToken: Token<RETAILER>,
    override val brandTokens: Set<Token<BRAND>>,
    override val recordDiscrepancies: Boolean = false,
) : ComputeBrandCartDetailsJob
