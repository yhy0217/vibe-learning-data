package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbAccountUser
import com.faire.layout.persistence.DbAccountUserTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.users.AccountUserEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_TEAM_MANAGEMENT)
internal class AccountUserEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbAccountUser,
    AccountUserEvent,
    Token<ACCOUNT_USER>,
    >() {

    override fun toEntityKey(event: AccountUserEvent): Token<ACCOUNT_USER> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<ACCOUNT_USER>>,
    ): Map<Token<ACCOUNT_USER>, DbAccountUser> {
        return session.createYawnCriteria(DbAccountUserTable) { dbEntity ->
            addIn(dbEntity.token, entityKeys)
        }.list().associateBy { it.token }
    }
}
