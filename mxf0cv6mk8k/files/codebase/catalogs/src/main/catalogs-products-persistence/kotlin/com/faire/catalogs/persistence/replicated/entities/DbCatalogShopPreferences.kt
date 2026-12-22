package com.faire.catalogs.persistence.replicated.entities

import com.faire.brand.ShopPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "shop_preferences")
class DbCatalogShopPreferences : DbReplicatedEntity<ShopPreferencesEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogShopPreferences>
        protected set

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
    var productImageTags: String? = null
        protected set

    @Column
    var useCustomProductSort: Boolean? = null
        protected set

    override fun sync(event: ShopPreferencesEvent) {
        brandToken = event.brandToken
        productImageTags = event.productImageTags
        useCustomProductSort = event.useCustomProductSort
    }

    override fun initialize(session: WriteSession, event: ShopPreferencesEvent) {
        this.id = Id.generate()
    }
}
