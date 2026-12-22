package com.faire.carts.persistence

import com.faire.brand.minimums.BrandMinimumPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_minimum_preferences")
@IdClass(DbBrandMinimumPreferences.PrimaryKey::class)
@TagProductArea(ProductArea.CART)
internal class DbBrandMinimumPreferences : DbReplicatedEntity<BrandMinimumPreferencesEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandMinimumPreferences> {
        @Column
        private lateinit var brandToken: Token<BRAND>
    }

    @javax.persistence.Id
    lateinit var brandToken: Token<BRAND>
        protected set

    @Transient
    override val id: Id<DbBrandMinimumPreferences> = Id.of(0)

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

    override fun sync(event: BrandMinimumPreferencesEvent) {
        brandToken = event.brandToken
        preorderMinimumGrouping = event.preorderMinimumGrouping
    }

    override fun initialize(session: WriteSession, event: BrandMinimumPreferencesEvent) = Unit
}
