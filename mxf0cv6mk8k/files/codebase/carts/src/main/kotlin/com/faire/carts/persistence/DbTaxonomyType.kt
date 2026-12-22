package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * This table represents a "product type" for a given DbProduct.
 * In an ideal world, this table would be named DbProductType.
 *
 * Note: A product can only have 1 product type.
 */
@YawnEntity
@Entity
@Table(name = "taxonomy_types")
@IdClass(DbTaxonomyType.PrimaryKey::class)
internal class DbTaxonomyType :
    DbExposedEntity<TAXONOMY_TYPE>,
    DbReplicatedEntity<TaxonomyTypeEvent> {
    @Transient
    override val id: Id<DbTaxonomyType> = Id.of(0)

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbTaxonomyType> {
        @Column
        private lateinit var token: Token<TAXONOMY_TYPE>
    }

    @javax.persistence.Id
    override lateinit var token: Token<TAXONOMY_TYPE>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var name: String

    override fun sync(event: TaxonomyTypeEvent) {
        token = event.token
        name = event.name
    }

    override fun initialize(session: WriteSession, event: TaxonomyTypeEvent) = Unit
}
