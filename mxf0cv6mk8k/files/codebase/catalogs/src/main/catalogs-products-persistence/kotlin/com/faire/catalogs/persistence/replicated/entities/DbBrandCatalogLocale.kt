package com.faire.catalogs.persistence.replicated.entities

import com.faire.brand.BrandCatalogLocaleEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_catalog_locales")
@TagProductArea(ProductArea.TRANSLATIONS)
class DbBrandCatalogLocale :
    DbReplicatedEntity<BrandCatalogLocaleEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbBrandCatalogLocale>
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
    var active: Boolean = true
        protected set

    @Column
    lateinit var locale: LocaleKey
        protected set

    override fun sync(event: BrandCatalogLocaleEvent) {
        brandToken = event.brandToken
        locale = event.localeKey
        active = event.active
    }

    override fun initialize(session: WriteSession, event: BrandCatalogLocaleEvent) {
        id = Id.generate()
    }
}
