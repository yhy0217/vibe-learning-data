package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandRestrictedProductExemption
import com.faire.restricted_products.BrandRestrictedProductExemptionEvent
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
internal data class BrandRestrictedProductExemptionId(
    @Column(name = "brand_token", updatable = false, nullable = false)
    var brandToken: Token<BRAND>,

    @Column(updatable = false, nullable = false)
    @Enumerated(EnumType.STRING)
    var exemptionType: BrandRestrictedProductExemption.Type,

    @Transient
    override var id: Id<DbBrandRestrictedProductExemption> = Id.of(0),
) : CompositeId<DbBrandRestrictedProductExemption>

@YawnEntity
@Entity
@Table(name = "brand_restricted_product_exemptions")
internal class DbBrandRestrictedProductExemption :
    DbReplicatedEntity<BrandRestrictedProductExemptionEvent>,
    DbCompositeKeyEntity<BrandRestrictedProductExemptionId, DbBrandRestrictedProductExemption> {
    @EmbeddedId
    override lateinit var cid: BrandRestrictedProductExemptionId
        protected set

    @Column
    @Version
    protected var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var exemptionStatus: BrandRestrictedProductExemption.Status

    override fun sync(event: BrandRestrictedProductExemptionEvent) {
        cid = BrandRestrictedProductExemptionId(event.token, event.exemptionType)
        exemptionStatus = event.exemptionStatus
    }

    override fun initialize(session: WriteSession, event: BrandRestrictedProductExemptionEvent) = Unit
}
