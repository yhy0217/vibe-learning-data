package com.faire.catalogs.persistence.translations.entities

import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.YawnEntity
import com.google.common.hash.Hashing
import org.hibernate.annotations.Immutable
import org.jetbrains.annotations.VisibleForTesting
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table

/**
 * The `text` field is a STRING field in CRDB. Unlike MySQL, the text field doesn't have a hard limit of 64k, however
 * the documentation (https://www.cockroachlabs.com/docs/stable/string#size) does warn about performance issues above
 * this threshold. Lets cap it at 64k to avoid performance degradation and for consistency with [DbBackendTranslation]
 */
private const val MAX_TEXT_LENGTH = 65535

@YawnEntity
@Entity
@Immutable
@Table(name = "translated_strings")
class DbCatalogTranslatedString internal constructor() : DbTimestampedEntity() {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogTranslatedString>
        protected set

    @Column
    var text: String = ""
        protected set

    @Column
    lateinit var textHash: String
        protected set

    constructor(
        text: String,
    ) : this() {
        val safeText = text.take(MAX_TEXT_LENGTH)
        this.id = Id.generate()
        this.text = safeText
        this.textHash = hashText(safeText)
    }

    companion object {
        private val utf8Charset = Charsets.UTF_8

        fun createOrGetForEntity(
            session: WriteSession,
            text: String,
        ): DbCatalogTranslatedString {
            val textHash = hashText(text)

            // We use double check locking here. If we find the translation, we know we're done and there's no need to
            // lock the row.
            val dbExistingWithoutLock = singleByHashOrNullForUpdate(session, textHash)
            if (dbExistingWithoutLock != null) return dbExistingWithoutLock

            // If we didn't find it, we still need to double check, but this time we lock the row to avoid
            // index exceptions
            // or duplicate rows in case we need to create.
            val dbExisting = singleByHashOrNull(session, textHash)
            if (dbExisting != null) return dbExisting

            return create(session, text)
        }

        private fun singleByHashOrNullForUpdate(
            session: ReadSession,
            textHash: String,
        ): DbCatalogTranslatedString? {
            return session.createYawnCriteria(DbCatalogTranslatedStringTable) { string ->
                addEq(string.textHash, textHash)
            }.uniqueResult()
        }

        private fun singleByHashOrNull(
            session: ReadSession,
            textHash: String,
        ): DbCatalogTranslatedString? {
            return session.createYawnCriteria(DbCatalogTranslatedStringTable) { string ->
                addEq(string.textHash, textHash)
            }.forShare()
                .uniqueResult()
        }

        /**
         * This has a `flush()` immediately due to contention within the table. We want to ensure that the
         * row is written immediately.
         */
        @VisibleForTesting
        internal fun create(
            session: WriteSession,
            text: String,
        ): DbCatalogTranslatedString {
            val entity = session.save(DbCatalogTranslatedString(text))
            // This is will potentially fail on duplicate translations. This is *going* to happen.
            // Unfortunately, this means we must retry the transaction. Hibernate's in-memory transactions and
            // our save-event listeners will not be correct unless we let this fail out.
            session.flush()
            return entity
        }

        /**
         * Hash the data so we can search it efficiently to prevent translating text we already translated.
         * Note that changing this hash requires rehashing all existing translations and storing them in a new column.
         */
        fun hashText(text: String): String {
            // `setText()` automatically trims down to MAX_TEXT_LENGTH and uses the hash for that. Code in
            // other places that wants to see what we hash to needs to do the same when checking for match
            val safeText = text.take(MAX_TEXT_LENGTH)
            return Hashing.sha256().hashString(safeText, utf8Charset).toString()
        }
    }
}
