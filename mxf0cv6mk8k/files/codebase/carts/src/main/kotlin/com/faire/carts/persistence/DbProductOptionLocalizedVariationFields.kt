package com.faire.carts.persistence

import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class ProductOptionLocalizedVariationFieldsId(
    @Column(name = "product_option_token", updatable = false, nullable = false)
    var productOptionToken: Token<PRODUCT_OPTION>,

    @Column(updatable = false, nullable = false)
    var localeId: LocaleKey,

    @Transient
    override val id: Id<DbProductOptionLocalizedVariationFields> = Id.of(0),
) : CompositeId<DbProductOptionLocalizedVariationFields>

/*
 * The localized data here is currently replicated via RPC in [FetchVariationMapLocalizedDataJob] rather than using events.
 * These mechanisms will eventually be replaced pending upcoming improvements to translations
 */
@YawnEntity
@Entity
@Table(name = "product_option_localized_variation_fields")
internal class DbProductOptionLocalizedVariationFields :
    DbEntity,
    DbCompositeKeyEntity<ProductOptionLocalizedVariationFieldsId, DbProductOptionLocalizedVariationFields> {
    @EmbeddedId
    override lateinit var cid: ProductOptionLocalizedVariationFieldsId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", insertable = false, updatable = false)
    lateinit var productOption: DbProductOption

    @Column
    lateinit var styleName: String
        protected set

    @Column
    lateinit var styleGroupName: String
        protected set

    fun sync(variationFields: VariationFields) {
        this.styleName = variationFields.styleName
        this.styleGroupName = variationFields.styleGroupName
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            localeId: LocaleKey,
            variationFields: VariationFields,
        ): DbProductOptionLocalizedVariationFields {
            val dbEntity = DbProductOptionLocalizedVariationFields()
            dbEntity.cid = ProductOptionLocalizedVariationFieldsId(productOptionToken, localeId)
            dbEntity.styleName = variationFields.styleName
            dbEntity.styleGroupName = variationFields.styleGroupName
            session.save(dbEntity)
            return dbEntity
        }
    }
}
