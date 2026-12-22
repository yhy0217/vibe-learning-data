package com.faire.carts.persistence

import com.faire.yawn.project.YawnProjection

@YawnProjection
data class CartsUpmarketPlusRetailerStatus(
    val isUpmarketPlusRetailer: Boolean,
    val isCertificateOfInsuranceRequired: Boolean,
    val emailDomain: String? = null,
    val franchiseType: String? = null,
)
