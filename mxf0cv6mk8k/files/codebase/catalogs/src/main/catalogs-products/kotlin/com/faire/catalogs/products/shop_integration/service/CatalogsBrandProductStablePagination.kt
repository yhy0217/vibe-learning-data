package com.faire.catalogs.products.shop_integration.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.internal.service.BrandProductStablePagination
import com.faire.catalogs.products.internal.service.BrandProductStablePagination.Cursor
import com.faire.common.DateTimes
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.pagination.UpdatedAtStablePagination
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializer
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializer
import org.joda.time.DateTime

@TagProductArea(ProductArea.FAIRESYNC)
internal object CatalogsBrandProductStablePagination {
    private val dateTimeSerializer = JsonSerializer<DateTime?> { dateTime, _, _ -> JsonPrimitive(dateTime?.millis) }
    private val dateTimeDeserializer = JsonDeserializer { json, _, _ -> DateTimes.fromMillis(json.asLong) }

    private val gson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .registerTypeAdapter(DateTime::class.java, dateTimeSerializer)
        .registerTypeAdapter(DateTime::class.java, dateTimeDeserializer)
        .create()

    object CatalogsCursorSerialization : BrandProductStablePagination.CursorSerialization {
        // Catalogs can only serialize the catalogs-specific cursor.
        override fun serialize(cursor: Cursor<out DbCatalogProduct>): String {
            return when (cursor) {
                is UpdatedAtCursor -> gson.toJson(cursor, UpdatedAtCursor::class.java)
                else -> error("Unsupported type: ${this::class.qualifiedName}")
            }
        }

        override fun deserialize(serialized: String): Cursor<out DbCatalogProduct> {
            return gson.fromJson<UpdatedAtCursor>(serialized)
        }
    }

    /**
     * Because `DbProduct` does not inherit `DbTimestampedEntity`, we cannot use the base class only.
     * Therefore, each service specializes the cursor type in order to correctly inherit `UpdatedAtStablePagination`.
     * @see UpdatedAtStablePagination
     */
    data class UpdatedAtCursor(
        override val queryParams: BrandProductStablePagination.QueryParams,
        override val updatedAtMin: DateTime,
        override val updatedAtMinId: Id<DbCatalogProduct>,
    ) : UpdatedAtStablePagination.Cursor<DbCatalogProduct>,
        Cursor<DbCatalogProduct>
}
