package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.idv.BusinessIdentifier
import com.faire.proto.idv.BusinessIdentifier.IdentifierType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class BrandBusinessIdentifierId(
    @Column(name = "brand_token", updatable = false, nullable = false)
    var brandToken: Token<BRAND>,

    @Column(updatable = false, nullable = false)
    @Enumerated(EnumType.STRING)
    var identifierType: IdentifierType,

    @Transient
    override val id: Id<DbBrandBusinessIdentifier> = Id.of(0),
) : CompositeId<DbBrandBusinessIdentifier>

@YawnEntity
@Entity
@Table(name = "brand_business_identifiers")
internal class DbBrandBusinessIdentifier :
    DbEntity,
    DbCompositeKeyEntity<BrandBusinessIdentifierId, DbBrandBusinessIdentifier> {
    @EmbeddedId
    override lateinit var cid: BrandBusinessIdentifierId
        protected set

    @Column
    @Version
    protected var version: Long = 0

    @Column
    var identifierValue: String? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: BusinessIdentifier.IdentifierState
        protected set

    fun toBusinessIdentifier(): BusinessIdentifier {
        return BusinessIdentifier(
            identifierType = cid.identifierType,
            identifierValue = if (state == BusinessIdentifier.IdentifierState.VALID) identifierValue else null,
            state = state,
        )
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            businessIdentifier: BusinessIdentifier,
        ): DbBrandBusinessIdentifier {
            val dbIdentifier = DbBrandBusinessIdentifier()
            dbIdentifier.cid = BrandBusinessIdentifierId(brandToken, businessIdentifier.identifierType!!)
            dbIdentifier.identifierValue = businessIdentifier.identifierValue
            dbIdentifier.state = businessIdentifier.state!!
            session.save(dbIdentifier)
            return dbIdentifier
        }
    }
}
