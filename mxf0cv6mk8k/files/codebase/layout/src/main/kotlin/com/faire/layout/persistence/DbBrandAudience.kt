package com.faire.layout.persistence

import com.faire.brands.BrandAudienceEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandAudience
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_audiences")
internal class DbBrandAudience :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<BrandAudienceEvent> {
    @Transient
    override val id: Id<DbBrandAudience> = Id.of(0)

    @javax.persistence.Id
    @Column
    override lateinit var token: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var isApparel: Boolean = false
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var faireInferredCategory: BrandAudience.BrandCategory = BrandAudience.BrandCategory.OTHER
        protected set

    /**
     * Please consider using BrandPricePointDynamoBackedDataProvider to get brand price point info!!!
     * Only use this when needing it inside transaction
     */
    @Column
    var isMidPricePointPlus: Boolean = false
        protected set

    @Column
    var isElevatedMidPricePointPlus: Boolean = false
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "token", referencedColumnName = "token", insertable = false, updatable = false)
    var brand: DbBrand? = null
        protected set

    override fun sync(event: BrandAudienceEvent) {
        isApparel = event.isApparel
        isMidPricePointPlus = event.isMidPricePointPlus
        isElevatedMidPricePointPlus = event.isElevatedMidPricePointPlus
        faireInferredCategory = event.faireInferredCategory
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandAudienceEvent) {
        token = event.token
    }
}
