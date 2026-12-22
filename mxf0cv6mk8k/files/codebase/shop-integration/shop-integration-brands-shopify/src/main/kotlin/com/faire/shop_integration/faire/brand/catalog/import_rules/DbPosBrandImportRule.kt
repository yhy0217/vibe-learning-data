package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.shop_integration.ImportRule as ImportRuleProto

@LoggedEntity
@YawnEntity
@Entity
@Table(name = "pos_brand_import_rules")
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
@IdClass(DbPosBrandImportRule.PrimaryKey::class)
internal class DbPosBrandImportRule : DbExposedEntity<RETAILER_POS_BRAND_IMPORT_RULE>, DbTimestampedEntity() {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbPosBrandImportRule> {
        @Column(name = "token")
        private lateinit var token: Token<RETAILER_POS_BRAND_IMPORT_RULE>
    }

    @Transient
    override val id: Id<DbPosBrandImportRule> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_POS_BRAND_IMPORT_RULE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var brandLink: DbBrandLink
        protected set

    @Column(nullable = false)
    var position: Int = 0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var conditionType: ImportRuleConditionType
        protected set

    @Column
    var conditionValue: String? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var faireFieldName: ImportRuleField
        protected set

    @Column(nullable = false)
    var faireFieldValue: String = ""

    @Column(nullable = false)
    var deleted: Boolean = false

    fun toProto(): ImportRuleProto {
        return ImportRuleProto(
            token = token.id,
            conditionType = ImportRuleProtoMapper.toProto(conditionType),
            conditionValue = conditionValue,
            fieldValue = faireFieldValue.ifEmpty { null },
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            position: Int,
            conditionType: ImportRuleConditionType,
            conditionValue: String?,
            faireFieldName: ImportRuleField,
            faireFieldValue: String,
        ): DbPosBrandImportRule {
            return session.save(
                DbPosBrandImportRule().apply {
                    this.token = Token.generate()
                    this.brandLink = dbBrandLink
                    this.position = position
                    this.conditionType = conditionType
                    this.conditionValue = conditionValue
                    this.faireFieldName = faireFieldName
                    this.faireFieldValue = faireFieldValue
                },
            )
        }
    }
}
