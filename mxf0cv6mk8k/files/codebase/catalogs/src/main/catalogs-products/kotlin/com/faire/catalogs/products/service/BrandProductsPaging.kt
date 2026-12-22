@file:TagProductArea(ProductArea.BULK_PRODUCT_EDIT)

package com.faire.catalogs.products.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import java.util.Base64

/**
 * Use [first] for the initial cursor, then round-trip [PagedResult.nextPageToken] handed back on
 * each response. For persistence or wire transport, use [encodeToPageToken] and
 * [decodeFromPageToken].
 */
internal data class BrandProductsPageToken(
    val afterProductToken: Token<PRODUCT>?,
    val selectionSnapshotAtMillis: Long?,
) {
    fun encodeToPageToken(gson: Gson): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(gson.toJson(this).toByteArray(Charsets.UTF_8))

    companion object {
        fun first(selectionSnapshotAtMillis: Long? = null): BrandProductsPageToken =
            BrandProductsPageToken(
                afterProductToken = null,
                selectionSnapshotAtMillis = selectionSnapshotAtMillis,
            )

        fun decodeFromPageToken(gson: Gson, encoded: String): BrandProductsPageToken {
            val decoded = try {
                val json = Base64.getUrlDecoder().decode(encoded).toString(Charsets.UTF_8)
                gson.fromJson(json, BrandProductsPageToken::class.java)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("Invalid page token", e)
            } catch (e: JsonSyntaxException) {
                throw IllegalArgumentException("Invalid page token", e)
            }
            return requireNotNull(decoded) { "Invalid page token" }
        }
    }
}

internal data class PagedResult<T>(
    val items: List<T>,
    val nextPageToken: BrandProductsPageToken?,
)
