package com.faire.catalogs.product_change_history.persistence.entities

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.testing.OpenForTesting
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import org.jetbrains.annotations.VisibleForTesting
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

/**
 * Audit log entry recording a single field change to a product or one of its nested entities.
 *
 * This entity provides a detailed, immutable record of changes made to *tracked* fields on product and their related entities
 * (such as product options, option prices and inventory) and is meant to be be exposed to brands.
 *
 * This class intentionally doesn't have extensive field validations (e.g. ensuring both [changeUserToken] and [changeApiPartnerToken] are
 * not null), and validations must be performed at the service layer.
 */
@YawnEntity
@Entity
@Table(name = "product_change_history_entries")
@Immutable
@OpenForTesting
internal class DbProductChangeHistoryEntry internal constructor() : DbExposedEntity<PRODUCT_CHANGE_HISTORY_ENTRY> {
    // DbEntity requires an id field, but this table uses token as the primary key.
    @Transient
    override val id: Id<DbProductChangeHistoryEntry> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false)
    override lateinit var token: Token<PRODUCT_CHANGE_HISTORY_ENTRY>
        protected set

    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    lateinit var versionId: String
        protected set

    @Column(nullable = false)
    lateinit var changedAt: DateTime
        protected set

    // TODO(FD-310360): rename column before release
    @Column(name = "entity_name", nullable = false)
    lateinit var entityTableName: String
        protected set

    @Column(nullable = false)
    lateinit var entityIdentifier: String
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var changeOperation: ChangeOperation
        protected set

    @Column(nullable = true)
    @Enumerated(EnumType.STRING)
    var changeSource: Product.CreatedWith? = null
        protected set

    /**
     * User token who made the change. Null if change was not made by an user.
     */
    @Column
    var changeUserToken: Token<USER>? = null

    /**
     * API Partner token who made the change. Null if change was not made by an API partner.
     */
    @Column
    var changeApiPartnerToken: Token<API_PARTNER>? = null

    @Column
    var productOptionToken: Token<PRODUCT_OPTION>? = null
        protected set

    /**
     * The [productOptionName] is intentionally denormalized and stored in the brand's catalog locale at the time of the change.
     * This allows displaying the historical product option name even if it's later changed or deleted.
     */
    @Column
    var productOptionName: String? = null
        protected set

    /**
     * Set only for on-hand inventory changes. Null for other fields, and for on-hand rows logged before this column
     * existed, which are always changes at the brand's own location.
     */
    @Column
    var inventoryLocationToken: Token<INVENTORY_LOCATION>? = null
        protected set

    @Column(nullable = false)
    lateinit var fieldName: String
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fieldType: ProductFieldChange.FieldType
        protected set

    @Column
    var beforeValue: String? = null
        protected set

    @Column
    var afterValue: String? = null
        protected set

    /**
     * For debugging purposes, in case brands asks questions about specific changes.
     */
    @VisibleForTesting
    @Column(nullable = true)
    var mdcOp: String? = null
        protected set

    /**
     * For debugging purposes, in case brands asks questions about specific changes.
     */
    @VisibleForTesting
    @Column(nullable = true)
    var mdcRop: String? = null
        protected set

    fun toProductChangeHistoryEntryData(
        inventoryLocation: InventoryLocation?,
    ): ProductChangeHistoryEntryData = ProductChangeHistoryEntryData(
        versionId = versionId,
        fieldName = fieldName,
        fieldType = fieldType,
        entityIdentifier = entityIdentifier,
        beforeValue = beforeValue,
        afterValue = afterValue,
        changeOperation = changeOperation,
        productOptionToken = productOptionToken,
        productOptionName = productOptionName,
        inventoryLocation = inventoryLocation,
        changedAt = changedAt,
        changeSource = changeSource,
        changeUserToken = changeUserToken,
        changeApiPartnerToken = changeApiPartnerToken,
    )

    @VisibleForTesting
    internal constructor(
        token: Token<PRODUCT_CHANGE_HISTORY_ENTRY>,
        productToken: Token<PRODUCT>,
        versionId: String,
        changedAt: DateTime,
        entityTableName: String,
        entityIdentifier: String,
        changeOperation: ChangeOperation,
        changeSource: Product.CreatedWith?,
        changeUserToken: Token<USER>?,
        changeApiPartnerToken: Token<API_PARTNER>?,
        productOptionToken: Token<PRODUCT_OPTION>?,
        productOptionName: String?,
        fieldName: String,
        fieldType: ProductFieldChange.FieldType,
        beforeValue: String?,
        afterValue: String?,
        mdc: String?,
        mdcRop: String?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    ) : this() {
        this.token = token
        this.productToken = productToken
        this.versionId = versionId
        this.changedAt = changedAt
        this.entityTableName = entityTableName
        this.entityIdentifier = entityIdentifier
        this.changeOperation = changeOperation
        this.changeSource = changeSource
        this.changeUserToken = changeUserToken
        this.changeApiPartnerToken = changeApiPartnerToken
        this.productOptionToken = productOptionToken
        this.productOptionName = productOptionName
        this.inventoryLocationToken = inventoryLocationToken
        this.fieldName = fieldName
        this.fieldType = fieldType
        this.beforeValue = beforeValue
        this.afterValue = afterValue
        this.mdcOp = mdc
        this.mdcRop = mdcRop
    }
}
