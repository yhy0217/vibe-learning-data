package com.faire.carts.filter_sections

import com.faire.common.Token
import com.faire.common.TokenType.USER

/**
 * Filter arguments available for GET /carts/{cartToken} . All the members of this class are AND-ed together
 */
data class FilterArguments(
    // If the query is not null, we will match it against the brand name, product name and product sku (brand code)
    val query: String? = null,
    // If not empty, we restrict to brand carts modified by these users
    val collaboratorUserTokens: List<Token<USER>> = listOf(),
    // If true, we restrict to brand carts that have been submitted for review
    val submittedForReview: Boolean = false,
    // If true, we restrict to brand carts that have been saved for later. If false, we don't apply any filter
    val onlySavedForLater: Boolean = false,
    // If true, we restrict to brand carts that contain a sale. If false, we don't apply any filter
    val onlyContainsSale: Boolean = false,
)
