package com.faire.catalogs.persistence.restock.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

/**
 * A one-time subscription of an admin ([adminUserToken]) to the restock of a [productOptionToken] on behalf of a
 * [retailerToken]. It is active until [completedAt] is set, which happens once the notification has been issued.
 */
@YawnEntity
@Entity
@Table(name = "admin_restock_notifications")
@TagProductArea(ProductArea.UPMARKET_PLUS)
class DbAdminRestockNotification : DbTimestampedEntity {

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var id: Id<DbAdminRestockNotification>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var adminUserToken: Token<USER>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var slackUserId: String
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column
    var completedAt: DateTime? = null
        protected set

    private constructor(
        adminUserToken: Token<USER>,
        slackUserId: String,
        retailerToken: Token<RETAILER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ) : super() {
        this.id = Id.generate()
        this.adminUserToken = adminUserToken
        this.slackUserId = slackUserId
        this.retailerToken = retailerToken
        this.productOptionToken = productOptionToken
    }

    fun markComplete(completedAt: DateTime) {
        this.completedAt = completedAt
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            adminUserToken: Token<USER>,
            slackUserId: String,
            retailerToken: Token<RETAILER>,
            productOptionToken: Token<PRODUCT_OPTION>,
        ): DbAdminRestockNotification {
            return session.save(
                DbAdminRestockNotification(
                    adminUserToken = adminUserToken,
                    slackUserId = slackUserId,
                    retailerToken = retailerToken,
                    productOptionToken = productOptionToken,
                ),
            )
        }
    }
}
