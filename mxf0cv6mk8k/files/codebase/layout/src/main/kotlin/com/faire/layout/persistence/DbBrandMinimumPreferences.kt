package com.faire.layout.persistence

import com.faire.brand.minimums.BrandMinimumPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_minimum_preferences")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbBrandMinimumPreferences : DbReplicatedEntity<BrandMinimumPreferencesEvent> {
    @Transient
    override val id: Id<DbBrandMinimumPreferences> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var preorderMinimumGrouping: PreorderMinimumGrouping
        protected set

    override fun initialize(session: WriteSession, event: BrandMinimumPreferencesEvent) {
        this.brandToken = event.brandToken
    }

    override fun sync(event: BrandMinimumPreferencesEvent) {
        preorderMinimumGrouping = event.preorderMinimumGrouping
    }
}
