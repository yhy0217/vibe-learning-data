package com.faire.layout.persistence

import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toSlug
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeLocalizedDataEvent
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Root
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Site
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.OrderBy
import org.hibernate.annotations.Where
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "taxonomy_attributes")
internal class DbTaxonomyAttribute :
    DbExposedEntity<TAXONOMY_ATTRIBUTE>,
    DbReplicatedEntity<TaxonomyAttributeEvent>,
    DynamoLocalizableWireable<TaxonomyAttribute> {

    @Transient
    override val id: Id<DbTaxonomyAttribute> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(length = Slug.DEFAULT_MAX_SLUG_LENGTH)
    lateinit var slug: Slug<TaxonomyAttribute>
        protected set

    @Column(length = MAX_NAME_LENGTH, nullable = false)
    lateinit var name: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column(length = MAX_NAME_LENGTH)
    var uniqueAdminDisplayName: String? = null
        protected set

    @Column(length = MAX_BRAND_TOOLTIP_MESSAGE_LENGTH)
    var brandTooltipMessage: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "brandTooltipMessage",
        field = LocalizableField.TAXONOMY_ATTRIBUTES__BRAND_TOOLTIP_MESSAGE,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var brandTooltipMessageLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var type: TaxonomyAttributeType? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var dataSource: TaxonomyAttribute.DataSource
        protected set

    @Column
    var isFilterable: Boolean = false
        protected set

    @Column
    var displayOnProductPage: Boolean = false
        protected set

    @Column
    var displayAsPill: Boolean = false
        protected set

    @Column
    var maxNumberOfValues: Long? = null
        protected set

    @Column
    var valueUpperLimit: Long? = null
        protected set

    @Column
    var valueLowerLimit: Long? = null
        protected set

    /**
     * Parity contract with `DbBackendTaxonomyAttribute.numberOfFractionalDigits`: the scale a `DECIMAL` or
     * `PERCENTAGE` attribute's `intValue` must be rendered at. A null here is indistinguishable from a genuinely
     * absent value, so any caller formatting such a value MUST treat null as "unknown scale" rather than zero
     * until the rows replicated before this column existed are backfilled (EVA-629).
     */
    @Column
    var numberOfFractionalDigits: Int? = null
        protected set

    /**
     * Nullable even though [TaxonomyAttributeEvent.supportedTargets] is not: a non-null column defaulted to
     * `PRODUCT_OR_PRODUCT_VARIATION` would make every row replicated before this column existed claim to support
     * both targets, silently misreporting a `PRODUCT_VARIANT_ONLY` attribute. Null means "not yet replicated" until
     * the backfill runs (EVA-629); every event-synced row carries the real value.
     */
    @Column
    @Enumerated(EnumType.STRING)
    var supportedTargets: SupportedTargets? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var productVariationType: ProductVariationType? = null
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomy_attribute_token", referencedColumnName = "token")
    @Where(clause = "deleted = false")
    @OrderBy(clause = "sequence ASC")
    var taxonomyAttributeValues: MutableList<DbTaxonomyAttributeValue> = mutableListOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomy_attribute_token", referencedColumnName = "token")
    var localizedData = mutableListOf<DbLocalizedData>()
        protected set

    override fun sync(event: TaxonomyAttributeEvent) {
        slug = event.slug.toSlug()
        name = event.name
        uniqueAdminDisplayName = event.uniqueAdminDisplayName
        brandTooltipMessage = event.brandTooltipMessage
        type = event.type
        dataSource = event.dataSource
        isFilterable = event.isFilterable
        displayOnProductPage = event.displayOnProductPage ?: false
        displayAsPill = event.displayAsPill ?: false
        maxNumberOfValues = event.maxNumberOfValues
        valueUpperLimit = event.valueUpperLimit
        valueLowerLimit = event.valueLowerLimit
        numberOfFractionalDigits = event.numberOfFractionalDigits
        supportedTargets = event.supportedTargets
        productVariationType = event.productVariationType
        deleted = event.deleted
        sourceVersion = event.version
        nameLocalizableStringId = event.nameLocalizableStringId
        brandTooltipMessageLocalizableStringId = event.brandTooltipMessageLocalizableStringId
    }

    override fun initialize(session: WriteSession, event: TaxonomyAttributeEvent) {
        token = event.token
    }

    fun getDataForLocale(localeKey: LocaleKey): DbLocalizedData? {
        TaxonomyLegacyLocalizedDataReadMetric.increment(Site.ENTITY_LOCALIZED_DATA, Root.TAXONOMY_ATTRIBUTE)
        return localizedData.firstOrNull { it.cid.localeId == localeKey }
            ?: localizedData.firstOrNull { it.cid.localeId == localeKey.broadenKeyScope() }
    }

    override fun rootEntityToken(): Token<*> = token

    /**
     * Wires the attribute with its name in the adapter's locale from the CRDB localized data, then the column.
     * English and the pseudo-locales read the column without loading the localized data.
     *
     * Leaves `uniqueAdminDisplayName`, `supportedTargets`, `productVariationType`, `valueUpperLimit`,
     * `valueLowerLimit`, `numberOfFractionalDigits` and `brandTooltip` null.
     */
    override fun toWire(wireAdapter: WireAdapter): TaxonomyAttribute {
        val localeKey = wireAdapter.getStringTranslator().getLocaleKey()
        val localizedName = if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            name
        } else {
            getDataForLocale(localeKey)?.name ?: name
        }
        return TaxonomyAttribute(
            token = token.id,
            slug = slug.id,
            name = localizedName,
            isFilterable = isFilterable,
            type = type,
            displayOnProductPage = displayOnProductPage,
            displayAsPill = displayAsPill,
            maxNumberOfValues = maxNumberOfValues,
            dataSource = dataSource,
        )
    }

    override fun localize(proto: TaxonomyAttribute, adapter: WireAdapter): TaxonomyAttribute {
        val localeKey = adapter.getStringTranslator().getLocaleKey()
        if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            return proto
        }
        return proto.copy(
            name = adapter.localize(this, DbTaxonomyAttribute::name)?.ifBlank { null }
                ?: getDataForLocale(localeKey)?.name
                ?: proto.name,
        )
    }

    @YawnEntity
    @Entity
    @Table(name = "taxonomy_attributes_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<TaxonomyAttributeLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData> {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "taxonomy_attribute_token", nullable = false)
            var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId

        @Column
        @Version
        var version: Long = 0
            protected set

        @Column
        override var sourceVersion: Long = 0

        @Column
        lateinit var name: String
            protected set

        override fun sync(event: TaxonomyAttributeLocalizedDataEvent) {
            name = event.nameTranslation.text
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: TaxonomyAttributeLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                taxonomyAttributeToken = event.parentToken,
            )
        }
    }

    companion object {
        const val MAX_NAME_LENGTH = 255
        const val MAX_BRAND_TOOLTIP_MESSAGE_LENGTH = 1024
    }
}
