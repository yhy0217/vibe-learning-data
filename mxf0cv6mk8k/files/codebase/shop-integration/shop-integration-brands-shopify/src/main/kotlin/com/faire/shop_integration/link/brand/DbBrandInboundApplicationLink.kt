package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.common.toDateTime
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink.BrandInboundApplicationLinkState.LINKED
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink.BrandInboundApplicationLinkState.UNLINKED
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table

@LoggedEntity
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@YawnEntity
@Entity
@Table(name = "brand_inbound_application_links")
internal class DbBrandInboundApplicationLink : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandInboundApplicationLink>

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var linkState: BrandInboundApplicationLinkState
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var posLink: DbPosLink
        protected set

    @Column(nullable = false)
    lateinit var brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION>
        protected set

    fun unlink() {
        linkState = UNLINKED
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            dbPosLink: DbPosLink,
            applicationToken: Token<BRAND_INBOUND_APPLICATION>,
        ): DbBrandInboundApplicationLink {
            val dbBrandInboundApplicationLink = DbBrandInboundApplicationLink().apply {
                val now = clock.currentInstant().toDateTime()
                posLink = dbPosLink
                linkState = LINKED
                brandInboundApplicationToken = applicationToken
                createdAt = now
                updatedAt = now
            }
            session.save(dbBrandInboundApplicationLink)

            return dbBrandInboundApplicationLink
        }
    }

    enum class BrandInboundApplicationLinkState {
        /**
         * The Faire brand inbound application is disconnected.
         */
        UNLINKED,

        /**
         * The Faire brand inbound application is connected.
         */
        LINKED,
    }
}
