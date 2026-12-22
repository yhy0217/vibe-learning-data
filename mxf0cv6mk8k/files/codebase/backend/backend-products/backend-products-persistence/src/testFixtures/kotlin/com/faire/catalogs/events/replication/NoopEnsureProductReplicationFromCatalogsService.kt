package com.faire.catalogs.events.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

object NoopEnsureProductReplicationFromCatalogsService : EnsureProductReplicationFromCatalogsService {
    override fun checkAndForceProductsAndOptionsReplication(productTokens: Set<Token<PRODUCT>>) = Unit

    override fun checkAndForceProductOptionsReplication(productOptionTokens: Set<Token<PRODUCT_OPTION>>) = Unit

    override fun checkAndAttemptProductOptionsReplication(productOptionTokens: Set<Token<PRODUCT_OPTION>>) = Unit

    override fun checkAndForceProductsReplication(productTokens: Set<Token<PRODUCT>>) = Unit

    override fun checkAndAttemptProductsReplication(productTokens: Set<Token<PRODUCT>>) = Unit
}
