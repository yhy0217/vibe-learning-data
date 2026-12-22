package com.faire.catalogs.persistence.bulk_editor.entities

import com.faire.catalogs.proto.BulkEditorView
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_EDITOR_VIEW
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.CollectionTable
import javax.persistence.Column
import javax.persistence.ElementCollection
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.Table

/**
 * Represents a saved view in the bulk product editor.
 *
 * A view captures the set of columns a brand has chosen to display in the bulk editor, identified
 * by a user-defined name. Brands can create multiple views to quickly switch between different
 * column layouts.
 *
 * Each view belongs to a single brand ([brandToken]) and names ([name]) must be unique per brand.
 */
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
@YawnEntity
@Entity
@Table(name = "bulk_editor_views")
class DbBulkEditorView : DbTimestampedEntity, DbExposedEntity<BULK_EDITOR_VIEW>, Wireable<BulkEditorView> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBulkEditorView>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<BULK_EDITOR_VIEW>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    lateinit var name: String
        protected set

    @ElementCollection(fetch = FetchType.EAGER, targetClass = String::class)
    @CollectionTable(name = "bulk_editor_view_column_keys", joinColumns = [JoinColumn(name = "bulk_editor_view_token")])
    @Column(name = "column_key")
    var columnKeys: Set<String> = setOf()
        protected set

    private constructor(brandToken: Token<BRAND>, name: String, columnKeys: Set<String>) : super() {
        id = Id.generate()
        token = Token.generate<BULK_EDITOR_VIEW>()
        this.brandToken = brandToken
        this.name = name
        this.columnKeys = columnKeys
    }

    fun updateName(name: String) {
        this.name = name
    }

    fun updateColumnKeys(columnKeys: Set<String>) {
        this.columnKeys = columnKeys
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            name: String,
            columnKeys: Set<String>,
        ): DbBulkEditorView {
            return session.save(DbBulkEditorView(brandToken = brandToken, name = name, columnKeys = columnKeys))
        }
    }

    override fun toWire(wireAdapter: WireAdapter): BulkEditorView {
        return BulkEditorView(
            token = token.id,
            name = name,
            columnKeys = columnKeys.toList(),
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
        )
    }
}
