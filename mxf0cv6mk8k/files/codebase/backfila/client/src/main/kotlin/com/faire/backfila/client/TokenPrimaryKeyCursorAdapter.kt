package com.faire.backfila.client

import com.faire.common.Token
import com.faire.common.toToken
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8

internal object TokenPrimaryKeyCursorAdapter : PrimaryKeyCursorAdapter<Token<*>> {
    override fun toByteString(pk: Token<*>): ByteString {
        return pk.id.encodeUtf8()
    }

    override fun fromByteString(byteString: ByteString): Result<Token<*>> {
        return Result.success(byteString.utf8().toToken<Any>())
    }

    override fun toDatabaseColumn(pk: Token<*>): Any {
        return pk.id
    }
}
