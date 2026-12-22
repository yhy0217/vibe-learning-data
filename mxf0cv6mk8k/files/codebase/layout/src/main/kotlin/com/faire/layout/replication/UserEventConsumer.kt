package com.faire.layout.replication

import com.faire.brand.BrandMinimums
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.flatMapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbUser
import com.faire.layout.persistence.DbUserTable
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.users.UserEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class UserEventConsumer @Inject constructor(
    private val brandMinimums: BrandMinimums,
) : BatchReplicatedEntityEventConsumer<DbUser, UserEvent, Token<USER>>() {

    override fun toEntityKey(event: UserEvent): Token<USER> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<USER>>,
    ): Map<Token<USER>, DbUser> {
        return session.createYawnCriteria(DbUserTable) { user ->
            addIn(user.token, entityKeys)
        }.list().associateBy { it.token }
    }

    override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<DbUser>,
        events: Collection<UserEvent>,
    ) {
        val affectedRetailers = dbEntities.flatMapToSet { it.retailersWithChangedContact }
        if (affectedRetailers.isEmpty()) return

        session.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            brandMinimums.invalidateAccountBrandCustomersCache(affectedRetailers)
        }
    }
}
