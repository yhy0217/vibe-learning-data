package com.faire.layout.persistence

import com.faire.brand.style.BrandStyleEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@Entity
@Table(name = "brand_styles")
internal class DbBrandStyle internal constructor() :
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<BrandStyleEvent> {
    @Transient
    override val id: Id<DbBrandStyle> = Id.of(0L)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    override lateinit var token: Token<BRAND>
        protected set

    @Column
    var primaryColorHexCode: String? = null

    @Column
    var secondaryColorHexCode: String? = null

    override fun sync(event: BrandStyleEvent) {
        sourceVersion = event.version
        primaryColorHexCode = event.primaryColorHexCode
        secondaryColorHexCode = event.secondaryColorHexCode
    }

    override fun initialize(session: WriteSession, event: BrandStyleEvent) {
        this.token = event.token
    }
}
