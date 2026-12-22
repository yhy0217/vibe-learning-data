package com.faire.carts.replication

import com.faire.blacklister.BlacklistEvent
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandRetailerBlacklist
import com.faire.carts.persistence.DbBrandRetailerBlacklistTable
import com.faire.common.Token
import com.faire.common.TokenType.BLACKLIST
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BlacklistRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.RISK_OPS)

@Singleton
@TagProductArea(ProductArea.CART)
internal class BlacklistEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandRetailerBlacklist, BlacklistEvent, Token<BLACKLIST>>() {
    // Cart service only cares about maker retailer pair blacklists (needed to validate cart items)
    override fun shouldConsume(event: BlacklistEvent): Boolean {
        if (event.action != BlacklistRequest.BlacklistAction.MAKER_RETAILER_PAIR) {
            return false
        }

        if (event.retailerToken != null && event.brandToken != null) {
            return true
        } else {
            logger.error("MAKER_RETAILER_PAIR Event is missing retailerToken or brandToken: $event ")
            return false
        }
    }

    override fun toEntityKey(event: BlacklistEvent): Token<BLACKLIST> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BLACKLIST>>,
    ): Map<Token<BLACKLIST>, DbBrandRetailerBlacklist> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandRetailerBlacklistTable) { blacklist ->
                    addIn(blacklist.token, chunk)
                }
                    .list()
            }
            .associateBy { it.token }
    }
}
