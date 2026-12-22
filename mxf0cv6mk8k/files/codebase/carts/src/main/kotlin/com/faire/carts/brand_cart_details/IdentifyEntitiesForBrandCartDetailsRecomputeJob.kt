package com.faire.carts.brand_cart_details

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.jobqueue.MqJob

/**
 * This job is responsible for identifying brand carts related to the given entities,
 * and publishing [SystemRecomputeBrandCartDetailsJob]s for those brand carts.
 *
 * Unfortunately, this cannot be a generic data class since the SQS config will think multiple of the same job class have been bound,
 * even though the type argument differs. Therefore we resort to inheritance instead.
 *
 * @property entityTokens The entities for which to identify brand carts.
 * @property cursor The cursor token for pagination, to be handled internally by the job handler. The initial job should have a null cursor.
 */
internal interface IdentifyEntitiesForBrandCartDetailsRecomputeJob<T : TokenType> : MqJob {
    val entityTokens: Set<Token<T>>
    val cursor: Token<BRAND_CART>?
}
