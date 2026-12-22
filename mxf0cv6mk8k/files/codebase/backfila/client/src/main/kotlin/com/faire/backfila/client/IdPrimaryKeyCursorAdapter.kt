package com.faire.backfila.client

import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8

internal object IdPrimaryKeyCursorAdapter : PrimaryKeyCursorAdapter<Id<*>> {
    override fun toByteString(pk: Id<*>): ByteString {
        return pk.toString().encodeUtf8()
    }

    override fun fromByteString(byteString: ByteString): Result<Id<*>> {
        val id = byteString.utf8().toLongOrNull()
            ?: return Result.failure(NumberFormatException())
        return Result.success(Id.of<DbEntity>(id))
    }

    override fun toDatabaseColumn(pk: Id<*>): Any {
        return pk
    }
}
