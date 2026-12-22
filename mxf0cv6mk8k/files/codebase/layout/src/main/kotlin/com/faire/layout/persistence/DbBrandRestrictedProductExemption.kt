package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.layout.persistence.DbBrandRestrictedProductExemption.LayoutBrandRestrictedProductExemptionId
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
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_restricted_product_exemptions")
internal class DbBrandRestrictedProductExemption :
    DbReplicatedEntity<BrandRestrictedProductExemptionEvent>,
    DbCompositeKeyEntity<LayoutBrandRestrictedProductExemptionId, DbBrandRestrictedProductExemption> {
    @Embeddable
    data class LayoutBrandRestrictedProductExemptionId(
        @Column
        val brandToken: Token<BRAND>,

        @Column
        @Enumerated(EnumType.STRING)
        val exemptionType: BrandRestrictedProductExemption.Type,
    ) : CompositeId<DbBrandRestrictedProductExemption> {
        override val id: Id<DbBrandRestrictedProductExemption>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: LayoutBrandRestrictedProductExemptionId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var exemptionStatus: BrandRestrictedProductExemption.Status
        protected set

    override fun sync(event: BrandRestrictedProductExemptionEvent) {
        exemptionStatus = event.exemptionStatus
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandRestrictedProductExemptionEvent) {
        this.cid = LayoutBrandRestrictedProductExemptionId(event.token, event.exemptionType)
    }
}
