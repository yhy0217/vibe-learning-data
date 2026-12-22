package com.faire.catalogs.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductTemplate
import com.faire.proto.data.ProductTemplateData
import com.faire.proto.data.TemplateField
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@LoggedEntity
@Table(name = "catalog_product_templates")
class DbCatalogProductTemplate :
    DbTimestampedEntity,
    DbExposedEntity<PRODUCT_TEMPLATE>,
    Wireable<ProductTemplate> {
    @Column(updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogProductTemplate>
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_TEMPLATE>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column
    lateinit var name: String
        protected set

    @Column(name = "name_lower", insertable = false, updatable = false)
    lateinit var nameLower: String
        protected set

    @Column
    @SerializeAsJson
    @LoggedEntity.Skip
    lateinit var data: ProductTemplateData
        protected set

    @Column
    var deleted: Boolean = false

    private constructor(name: String, brandToken: Token<BRAND>, data: ProductTemplateData) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.brandToken = brandToken
        this.name = name
        this.data = data
    }

    fun rename(newName: String) {
        name = newName
    }

    fun updateData(includedFields: List<TemplateField>, newData: ProductTemplateData) {
        data = newData.copy(includedFields = includedFields)
    }

    fun delete() {
        deleted = true
    }

    fun undelete() {
        deleted = false
    }

    override fun toWire(wireAdapter: WireAdapter): ProductTemplate {
        return ProductTemplate(
            token = token.id,
            brandToken = brandToken.id,
            name = name,
            includedFields = data.includedFields,
            templateData = data,
            updatedAt = updatedAt.millis,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            name: String,
            brandToken: Token<BRAND>,
            data: ProductTemplateData,
        ): DbCatalogProductTemplate {
            return session.save(DbCatalogProductTemplate(name = name, brandToken = brandToken, data = data))
        }
    }
}
