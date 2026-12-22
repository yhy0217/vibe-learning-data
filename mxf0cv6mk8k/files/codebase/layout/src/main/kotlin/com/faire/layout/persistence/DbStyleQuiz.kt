package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.STYLE_QUIZ
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.StyleQuizEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Note [com.faire.layout.replication.StyleQuizEventConsumer] is only storing the default store quizzes.
 */
@YawnEntity
@Entity
@Table(name = "style_quizzes")
internal class DbStyleQuiz : DbExposedEntity<STYLE_QUIZ>, DbReplicatedEntity<StyleQuizEvent> {
    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbStyleQuiz> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<STYLE_QUIZ>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Version
    @Column
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var started: Boolean = false
        protected set

    @Column
    var storeType: String? = null
        protected set

    @Column
    lateinit var sourceUpdatedAt: DateTime
        protected set

    override fun sync(event: StyleQuizEvent) {
        started = event.started
        sourceUpdatedAt = event.updatedAt
        storeType = event.storeType
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: StyleQuizEvent) {
        token = event.token
        retailerToken = event.retailerToken
    }
}
