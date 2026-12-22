package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.layout.persistence.DbLayoutProductVariationMapEntryValue.LayoutProductVariationMapEntryValueId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbImmutableDisplayableEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.EntryName
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.proto.data.Image
import com.faire.proto.data.ProductVariationMap
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_variation_map_entry_values")
internal class DbLayoutProductVariationMapEntryValue() :
    DbEntity,
    Wireable<ProductVariationMap.Entry.Value>,
    DbImmutableDisplayableEntity<DbLayoutImage>,
    DbCompositeKeyEntity<LayoutProductVariationMapEntryValueId, DbLayoutProductVariationMapEntryValue> {
    @Embeddable
    data class LayoutProductVariationMapEntryValueId(
        @Column(name = "product_token", nullable = false)
        var productToken: Token<PRODUCT>,

        @Column(nullable = false)
        var productVariationMapEntryName: EntryName,

        @Column(nullable = false, length = VALUE_MAX_LENGTH)
        var value: String,
    ) : CompositeId<DbLayoutProductVariationMapEntryValue> {
        override val id: Id<DbLayoutProductVariationMapEntryValue>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: LayoutProductVariationMapEntryValueId
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column(nullable = false)
    var orderIndex: Int = 0

    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var valueLocalizableStringId: LocalizableStringIdentifier? = null
        internal set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_variation_map_entry_value_image_joins",
        joinColumns = [
            JoinColumn(
                name = "product_token",
                insertable = false,
                updatable = false,
                nullable = false,
            ),
            JoinColumn(
                name = "product_variation_map_entry_name",
                insertable = false,
                updatable = false,
                nullable = false,
            ),
            JoinColumn(
                name = "value",
                insertable = false,
                updatable = false,
                nullable = false,
            ),
        ],
        inverseJoinColumns = [
            JoinColumn(
                name = "image_token",
                referencedColumnName = "token",
                insertable = false,
                updatable = false,
                nullable = false,
            ),
        ],
    )
    override var images = mutableSetOf<DbLayoutImage>()
        protected set(_) {
            throw IllegalStateException("Cannot set images directly. Use syncImage().")
        }

    constructor(
        productVariationMapEntry: DbLayoutProductVariationMapEntry,
        value: String,
        orderIndex: Int,
    ) : this() {
        this.cid = LayoutProductVariationMapEntryValueId(
            productToken = productVariationMapEntry.cid.productToken,
            productVariationMapEntryName = productVariationMapEntry.cid.name,
            value = value,
        )
        this.orderIndex = orderIndex
    }

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap.Entry.Value {
        return ProductVariationMap.Entry.Value(
            value_ = cid.value,
            image = images.firstOrNull()?.toWire(),
        )
    }

    fun syncImage(session: WriteSession, image: Image?) {
        val dbValue = this
        val imageJoins = getImageJoins(session, dbValue)
        require(imageJoins.size <= 1)

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = imageJoins,
            createsAndUpdates = listOfNotNull(image),
            getUniqueIdentifierFromInput = { it.token!!.toToken<IMAGE>() },
            getUniqueIdentifierFromDbEntity = { it.cid.imageToken },
            createDbEntity = { image ->
                val dbImageJoin = DbLayoutProductVariationMapEntryValueImageJoin(dbValue, image.token!!.toToken())
                session.save(dbImageJoin)

                DbLayoutImage.syncImage(session, currentImage = null, newImage = image)
            },
            updateDbEntity = { dbImageJoin, image ->
                val dbExistingImage = LayoutImageQueries.findByTokenOrNull(session, dbImageJoin.cid.imageToken)
                require(dbExistingImage == null || dbExistingImage.token.id == image.token) {
                    "Tried to update variation map entry value image with incorrect token"
                }

                DbLayoutImage.syncImage(session, dbExistingImage, image)!!
            },
            deleteDbEntity = { dbImageJoin ->
                session.delete(dbImageJoin)
                session.flush()
            },
        )
    }

    private fun getImageJoins(
        session: ReadSession,
        dbValue: DbLayoutProductVariationMapEntryValue,
    ): List<DbLayoutProductVariationMapEntryValueImageJoin> {
        return session.createYawnCriteria(DbLayoutProductVariationMapEntryValueImageJoinTable) { imageJoins ->
            addEq(imageJoins.cid.value, dbValue.cid.value)
            addEq(imageJoins.cid.productToken, dbValue.cid.productToken)
            addEq(imageJoins.cid.productVariationMapEntryName, dbValue.cid.productVariationMapEntryName)
        }.list()
    }
}
