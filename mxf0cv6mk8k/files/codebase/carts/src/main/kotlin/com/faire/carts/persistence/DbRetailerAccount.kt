package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_ACCOUNT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerAccountEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbRetailerAccount.PrimaryKey::class)
@Table(name = "retailer_accounts")
@TagProductArea(ProductArea.RETAILER_PROFILE_INFO)
internal class DbRetailerAccount :
    DbTimestampedEntity(),
    DbExposedEntity<RETAILER_ACCOUNT>,
    DbReplicatedEntity<RetailerAccountEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbRetailerAccount> {
        @Column(name = "token")
        private lateinit var token: Token<RETAILER_ACCOUNT>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_ACCOUNT>
        protected set

    @Transient
    override val id: Id<DbRetailerAccount> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column
    var isUpmarketPlusRetailer: Boolean = false
        protected set

    @Column
    var isCertificateOfInsuranceRequired: Boolean = false
        protected set

    @Column
    var emailDomain: String? = null
        protected set

    @Column
    var franchiseType: String? = null
        protected set

    override fun sync(event: RetailerAccountEvent) {
        token = event.token
        retailerToken = event.retailerToken
        isUpmarketPlusRetailer = event.isUpmarketPlusRetailer ?: false
        isCertificateOfInsuranceRequired = event.isCertificateOfInsuranceRequired ?: false
        emailDomain = event.emailDomain ?: event.emailAddress?.domainPart()
        franchiseType = event.franchiseType
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerAccountEvent) = Unit
}
