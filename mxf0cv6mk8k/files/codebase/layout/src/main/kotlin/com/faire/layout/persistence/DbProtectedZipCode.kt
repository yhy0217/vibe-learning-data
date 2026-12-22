package com.faire.layout.persistence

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
import com.faire.retailers.ListenableProtectedZipCodeEntity
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.EXCLUSIVITY)
@Entity
@Table(name = "protected_zip_codes")
internal class DbProtectedZipCode internal constructor() :
    DbExposedEntity<PROTECTED_ZIP_CODE>,
    DbReplicatedEntity<ProtectedZipCodeEvent>,
    ListenableProtectedZipCodeEntity {

    @Transient
    override val id: Id<DbProtectedZipCode> = Id.of(0)

    @javax.persistence.Id
    @Column
    override lateinit var token: Token<PROTECTED_ZIP_CODE>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var brandToken: Token<BRAND>

    /** If a Canadian postal code, we only store the first 3 characters.  */
    @Column
    override lateinit var zipCode: String

    @Column
    override var expiresAt: DateTime? = null

    override fun sync(event: ProtectedZipCodeEvent) {
        sourceVersion = event.version
        brandToken = event.brandToken
        expiresAt = event.expiresAt
        zipCode = event.zipCode
    }

    override fun initialize(session: WriteSession, event: ProtectedZipCodeEvent) {
        this.token = event.token
    }
}
