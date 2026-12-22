package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_PERSONALIZATION_SIGNALS
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerPersonalizationSignalsEvent
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "retailer_personalization_signal_categories")
@Table(name = "retailer_personalization_signal_categories")
internal class DbRetailerPersonalizationSignalCategory :
    DbTimestampedEntity,
    DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerPersonalizationSignalCategory>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var retailerPersonalizationSignalToken: Token<RETAILER_PERSONALIZATION_SIGNALS>
        protected set

    @Column(nullable = false, length = MAX_CATEGORY_PATH_LENGTH)
    lateinit var categoryPath: String
        protected set

    @Column
    var categoryLevel: Int? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    private constructor(
        signalToken: Token<RETAILER_PERSONALIZATION_SIGNALS>,
        event: RetailerPersonalizationSignalsEvent.CategoryEvent,
    ) : super() {
        id = Id.generate()
        retailerPersonalizationSignalToken = signalToken
        sync(event)
    }

    fun sync(event: RetailerPersonalizationSignalsEvent.CategoryEvent) {
        this.categoryPath = event.categoryPath
    }

    companion object {
        const val MAX_CATEGORY_PATH_LENGTH = 100
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            signalToken: Token<RETAILER_PERSONALIZATION_SIGNALS>,
            event: RetailerPersonalizationSignalsEvent.CategoryEvent,
        ): DbRetailerPersonalizationSignalCategory {
            return session.save(DbRetailerPersonalizationSignalCategory(signalToken = signalToken, event = event))
        }
    }
}
