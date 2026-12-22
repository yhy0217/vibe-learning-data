package com.faire.brand.seams

import com.faire.proto.data.BrandSpecificCredit
import com.faire.proto.data.FaireMoney

/**
 * Mirrors `com.faire.proto.data.RemainingCreditBalance`. Every field is nullable because the proto's fields are all
 * optional, and the consumers rely on that nullability (they skip a credit with no balance rather than failing).
 */
data class BrandPageRemainingCreditBalance(
    val creditToken: String?,
    val remainingCreditBalance: FaireMoney?,
    val remainingCreditExpirationDate: Long?,
    val creditType: BrandSpecificCredit.BrandSpecificCreditType?,
)
