package com.faire.misk.web.marshall

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.webserver.getHomeResourceType
import com.github.mustachejava.Mustache
import com.github.mustachejava.MustacheException
import com.github.mustachejava.MustacheFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.ResponseBody
import misk.web.marshal.GenericMarshallers
import misk.web.marshal.Marshaller
import misk.web.marshal.Marshaller.Companion.actualResponseType
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType
import okio.BufferedSink
import java.io.IOException
import java.io.OutputStreamWriter
import kotlin.reflect.KType

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

class TemplateMarshaller<T> private constructor(val mustacheFactory: MustacheFactory) : Marshaller<T> {
    override fun contentType(): MediaType = MediaTypes.TEXT_HTML_MEDIA_TYPE

    override fun responseBody(o: T): ResponseBody {
        if (o is ResponseBody) return o

        return object : ResponseBody {
            override fun writeTo(sink: BufferedSink) {
                val out = OutputStreamWriter(sink.outputStream())
                val temp = o as Any
                val template = checkNotNull(temp.javaClass.getHomeResourceType()) { "no @Template" }
                val path = template.templatePath

                val mustache: Mustache = try {
                    mustacheFactory.compile(path)
                } catch (e: Exception) {
                    logger.error(e, "Couldn't compile template '$path'")
                    throw IOException(e)
                }

                try {
                    mustache.execute(out, temp)
                } catch (e: MustacheException) {
                    throw IOException(e)
                }
                out.flush()
            }
        }
    }

    @Singleton
    class Factory @Inject internal constructor(private val mustacheFactory: MustacheFactory) : Marshaller.Factory {
        override fun create(mediaType: MediaType, type: KType): Marshaller<Any>? {
            if (mediaType.type != MediaTypes.TEXT_HTML_MEDIA_TYPE.type ||
                mediaType.subtype != MediaTypes.TEXT_HTML_MEDIA_TYPE.subtype
            ) {
                return null
            }

            val responseType = actualResponseType(type)
            if (GenericMarshallers.canHandle(responseType)) return null
            return TemplateMarshaller(mustacheFactory)
        }
    }
}
