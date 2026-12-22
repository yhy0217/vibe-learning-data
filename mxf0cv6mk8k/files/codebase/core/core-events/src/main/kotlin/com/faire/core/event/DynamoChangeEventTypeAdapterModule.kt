package com.faire.core.event

import com.amazonaws.services.dynamodbv2.streamsadapter.model.RecordObjectMapper
import com.faire.core.gson.GsonConfigurationModule
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.TypeAdapter
import com.google.gson.TypeAdapterFactory
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import jakarta.inject.Inject

internal object DynamoChangeEventTypeAdapterModule : GsonConfigurationModule() {
    override fun configureGson() {
        addUnredactedTypeAdapterFactory().to<DynamoChangeEventTypeAdapterFactory>()
    }
}

internal class DynamoChangeEventTypeAdapterFactory @Inject constructor() : TypeAdapterFactory {
    private val recordObjectMapper by lazy { RecordObjectMapper() } // share this across subtypes
    override fun <T> create(gson: Gson, typeToken: TypeToken<T>): TypeAdapter<T>? {
        if (!DynamoDBChangeEvent::class.java.isAssignableFrom(typeToken.rawType)) {
            return null
        }

        return DynamoChangeRecordAdapter(recordObjectMapper, typeToken)
    }

    private class DynamoChangeRecordAdapter<R>(
        val recordObjectMapper: RecordObjectMapper,
        val typeToken: TypeToken<R>,
    ) : TypeAdapter<R>() {

        override fun write(writer: JsonWriter, value: R) {
            writer.jsonValue(recordObjectMapper.writeValueAsString(value))
        }

        override fun read(reader: JsonReader): R {
            val element = JsonParser.parseReader(reader)
            return recordObjectMapper.readValue(element.toString(), typeToken.rawType) as R
        }
    }
}
