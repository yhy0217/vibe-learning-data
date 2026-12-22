package com.faire.carts.replication

import com.faire.brand.ShopPreferencesEvent
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.persistence.DbShopPreferences
import com.faire.carts.persistence.DbShopPreferencesTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.RawBatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ShopPreferencesEventConsumer @Inject constructor() :
    RawBatchReplicatedEntityEventConsumer<
        DbShopPreferences,
        ShopPreferencesEvent,
        Token<BRAND>,
        >() {

    override fun toEntityKey(event: ShopPreferencesEvent): Token<BRAND> = event.brandToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbShopPreferences> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbShopPreferencesTable) { shopPreferences ->
                    addIn(shopPreferences.brandToken, chunk)
                }
                    .list()
            }
            .associateBy { it.brandToken }
    }

    override fun consumeBatch(events: List<ShopPreferencesEvent>) {
        transactor.callPrimary { session ->
            super.consumeBatch(events)

            val dbBrands = events.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
                session.createYawnCriteria(DbBrandTable) { brand ->
                    addIn(brand.token, chunk.map { it.brandToken })
                }
                    .list()
            }
            for (dbBrand in dbBrands) {
                // Calling an update() on Cacheable DbBrand forces an increment in version field. This mimics the parent-child
                // behaviour we have in monolith, and enables cart item issues framework logic.
                session.update(dbBrand)
            }
        }
    }
}
