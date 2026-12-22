package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table

@Entity
@Immutable
@Table(name = "brand_link_default_user_infos")
@YawnEntity
internal class DbBrandLinkDefaultUserInfo : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandLinkDefaultUserInfo>

    @Column(updatable = false, nullable = false)
    lateinit var brandLinkId: Id<DbBrandLink>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var userToken: Token<USER>
        protected set

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            dbBrandLinkId: Id<DbBrandLink>,
            defaultUserToken: Token<USER>,
        ): DbBrandLinkDefaultUserInfo {
            val dbBrandLinkDefaultUserInfo = DbBrandLinkDefaultUserInfo().apply {
                brandLinkId = dbBrandLinkId
                userToken = defaultUserToken
            }

            session.save(dbBrandLinkDefaultUserInfo)

            return dbBrandLinkDefaultUserInfo
        }

        fun createIfAbsent(
            session: WriteSession,
            dbBrandLinkId: Id<DbBrandLink>,
            defaultUserToken: Token<USER>,
        ): DbBrandLinkDefaultUserInfo {
            session.lockForUpdate(session.load(dbBrandLinkId))
            return BrandLinkDefaultUserTokenQueries.findDefaultUserToken(session, dbBrandLinkId)
                ?: create(session, dbBrandLinkId, defaultUserToken)
        }
    }
}
