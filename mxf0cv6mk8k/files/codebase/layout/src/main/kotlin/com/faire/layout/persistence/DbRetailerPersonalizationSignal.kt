package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_PERSONALIZATION_SIGNALS
import com.faire.common.mapToSet
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.GoogleStoreTypeSource
import com.faire.retailers.RetailerPersonalizationSignalsEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "retailer_personalization_signals")
@Table(name = "retailer_personalization_signals")
internal class DbRetailerPersonalizationSignal :
    DbExposedEntity<RETAILER_PERSONALIZATION_SIGNALS>,
    DbReplicatedEntity<RetailerPersonalizationSignalsEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerPersonalizationSignal>
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_PERSONALIZATION_SIGNALS>
        protected set

    @Column
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column
    lateinit var googleStoreType: String
        protected set

    @Column
    var translatedGoogleStoreType: String? = null
        protected set

    @Column
    var storeTypeDescription: String? = null
        protected set

    @Column
    var isPrimary: Boolean = false
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var source: GoogleStoreTypeSource
        protected set

    @Column
    var customStoreType: String? = null
        protected set

    @Column
    lateinit var createdAt: DateTime
        protected set

    @Column
    lateinit var updatedAt: DateTime
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: RetailerPersonalizationSignalsEvent) {
        this.googleStoreType = event.googleStoreType
        this.translatedGoogleStoreType = event.translatedGoogleStoreType
        this.storeTypeDescription = event.storeTypeDescription
        this.isPrimary = event.isPrimary
        this.source = event.source
        this.customStoreType = event.customStoreType
        this.updatedAt = event.updatedAt
        this.sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: RetailerPersonalizationSignalsEvent) {
        val existingCategories = session.createYawnCriteria(
            DbRetailerPersonalizationSignalCategoryTable,
        ) { row ->
            addEq(row.retailerPersonalizationSignalToken, token)
        }.list()

        val existingByKey = existingCategories.associateBy { it.categoryPath }
        val eventKeys = event.categories.mapToSet { it.categoryPath }

        for (existing in existingCategories) {
            if (existing.categoryPath !in eventKeys) {
                session.delete(existing)
            }
        }

        for (categoryEvent in event.categories) {
            val existing = existingByKey[categoryEvent.categoryPath]
            if (existing != null) {
                existing.sync(categoryEvent)
            } else {
                DbRetailerPersonalizationSignalCategory.Factory().create(
                    session = session,
                    signalToken = token,
                    event = categoryEvent,
                )
            }
        }

        val existingBrands = session.createYawnCriteria(
            DbRetailerPersonalizationSignalBrandTable,
        ) { row ->
            addEq(row.retailerPersonalizationSignalToken, token)
        }.list()

        val existingBrandTokens = existingBrands.mapToSet { it.brandToken }
        val eventBrandTokens = event.brands.mapToSet { it.brandToken }

        for (existing in existingBrands) {
            if (existing.brandToken !in eventBrandTokens) {
                session.delete(existing)
            }
        }

        for (brandEvent in event.brands) {
            if (brandEvent.brandToken !in existingBrandTokens) {
                DbRetailerPersonalizationSignalBrand.Factory().create(
                    session = session,
                    signalToken = token,
                    event = brandEvent,
                )
            }
        }
    }

    override fun initialize(session: WriteSession, event: RetailerPersonalizationSignalsEvent) {
        this.id = Id.generate()
        this.token = event.token
        this.retailerToken = event.retailerToken
        this.createdAt = event.createdAt
    }
}
