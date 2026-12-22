package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PROTECTED_ZIP_CODE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ProtectedZipCodeEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "protected_zip_codes")
@Table(name = "protected_zip_codes")
@TagProductArea(ProductArea.CART)
class DbProtectedZipCode internal constructor() : DbExposedEntity<PROTECTED_ZIP_CODE>, DbReplicatedEntity<ProtectedZipCodeEvent> {
    @Transient
    override val id: Id<DbProtectedZipCode> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PROTECTED_ZIP_CODE>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var expiresAt: DateTime? = null
        protected set

    @Column(nullable = false)
    lateinit var zipCode: String
        protected set

    override fun sync(event: ProtectedZipCodeEvent) {
        this.token = event.token
        this.sourceVersion = event.version
        this.brandToken = event.brandToken
        this.expiresAt = event.expiresAt
        this.zipCode = event.zipCode
    }

    override fun initialize(session: WriteSession, event: ProtectedZipCodeEvent) = Unit
}
