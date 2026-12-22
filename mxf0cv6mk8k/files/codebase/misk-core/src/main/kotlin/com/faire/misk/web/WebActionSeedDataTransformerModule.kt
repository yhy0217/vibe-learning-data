package com.faire.misk.web

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.DefaultEmptyOptionalSeedDataTransformer
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.reflect.findAnnotation
import com.faire.core.requests.RequestCookie
import com.faire.core.session.CurrentRequestInformationExtractor
import com.faire.core.session.RequestInformation
import com.faire.core.session.RequestInformationBuilder
import com.faire.webserver.MDCProductAreaProvider
import com.google.inject.Key
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScopedProviderModule
import misk.scope.SeedDataTransformer
import misk.web.HttpCall
import misk.web.PathPattern
import misk.web.WebActionSeedDataTransformerFactory
import java.util.Optional
import javax.servlet.http.HttpServletRequest
import kotlin.reflect.full.findAnnotation

internal object WebActionSeedDataTransformerModule : KAbstractModule() {
    override fun configure() {
        multibind<WebActionSeedDataTransformerFactory>().toInstance(optionalActionTransformerFactory)
        multibind<WebActionSeedDataTransformerFactory>().toInstance(optionalProductAreaTransformerFactory)
        multibind<WebActionSeedDataTransformerFactory>().toInstance(optionalHttpServletRequestTransformerFactory)
        multibind<WebActionSeedDataTransformerFactory>().toInstance(optionalHttpCallRequestTransformerFactory)
        multibind<WebActionSeedDataTransformerFactory>().toInstance(optionalPathPatternTransformerFactory)

        optionalBinder<CurrentRequestInformationExtractor>()
            .setBinding()
            .to<MiskCurrentRequestInformationExtractor>()

        install(
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindSeedData(object : TypeLiteral<Optional<Action>>() {})
                    bindSeedData(object : TypeLiteral<Optional<ProductArea>>() {})
                    bindSeedData(object : TypeLiteral<Optional<HttpServletRequest>>() {})
                    bindSeedData(object : TypeLiteral<Optional<HttpCall>>() {})
                    bindSeedData(object : TypeLiteral<Optional<PathPattern>>() {})
                }
            },
        )

        // add empty defaults for the various action-scoped data that misk provides so that we can create action scopes outside of misk
        // and not blow up on missing dependencies. For example, tasks should be able to start action scopes and call code that requires
        // one of these as a dependency.
        bindSet<SeedDataTransformer> {
            toInstance(object : DefaultEmptyOptionalSeedDataTransformer<Action>() {})
            toInstance(object : DefaultEmptyOptionalSeedDataTransformer<HttpServletRequest>() {})
            toInstance(object : DefaultEmptyOptionalSeedDataTransformer<HttpCall>() {})
            toInstance(object : DefaultEmptyOptionalSeedDataTransformer<PathPattern>() {})
        }
    }

    private val optionalActionTransformerFactory = object : WebActionSeedDataTransformerFactory {
        override fun create(
            pathPattern: PathPattern,
            action: Action,
        ): SeedDataTransformer {
            return object : SeedDataTransformer {
                override fun transform(seedData: Map<Key<*>, Any?>): Map<Key<*>, Any?> {
                    return seedData + mapOf(seedMapEntry(Optional.of(action)))
                }
            }
        }
    }

    private val optionalProductAreaTransformerFactory = object : WebActionSeedDataTransformerFactory {
        override fun create(
            pathPattern: PathPattern,
            action: Action,
        ): SeedDataTransformer {
            return object : SeedDataTransformer {
                override fun transform(seedData: Map<Key<*>, Any?>): Map<Key<*>, Any?> {
                    val area = action.function.findAnnotation<TagProductArea>()?.area
                        ?: action.functionAsJavaMethod?.declaringClass?.findAnnotation(TagProductArea::class.java)?.area

                    val seedEntry = if (area == null) {
                        MDCProductAreaProvider().get()
                    } else {
                        Optional.of(area)
                    }

                    return seedData + mapOf(seedMapEntry(seedEntry))
                }
            }
        }
    }

    private val optionalHttpServletRequestTransformerFactory = object : WebActionSeedDataTransformerFactory {
        override fun create(
            pathPattern: PathPattern,
            action: Action,
        ): SeedDataTransformer {
            return object : SeedDataTransformer {
                override fun transform(seedData: Map<Key<*>, Any?>): Map<Key<*>, Any?> {
                    val httpServletRequest = seedData.getValue(Key.get(HttpServletRequest::class.java))
                        ?: throw IllegalStateException("HttpServletRequest must be non-null in the seed map")
                    return seedData + mapOf(seedMapEntry(Optional.of(httpServletRequest as HttpServletRequest)))
                }
            }
        }
    }

    private val optionalHttpCallRequestTransformerFactory = object : WebActionSeedDataTransformerFactory {
        override fun create(
            pathPattern: PathPattern,
            action: Action,
        ): SeedDataTransformer {
            return object : SeedDataTransformer {
                override fun transform(seedData: Map<Key<*>, Any?>): Map<Key<*>, Any?> {
                    val httpCall = seedData.getValue(Key.get(HttpCall::class.java))
                        ?: throw IllegalStateException("HttpCall must be non-null in the seed map")
                    return seedData + mapOf(seedMapEntry(Optional.of(httpCall as HttpCall)))
                }
            }
        }
    }

    private val optionalPathPatternTransformerFactory = object : WebActionSeedDataTransformerFactory {
        override fun create(
            pathPattern: PathPattern,
            action: Action,
        ): SeedDataTransformer {
            return object : SeedDataTransformer {
                override fun transform(seedData: Map<Key<*>, Any?>): Map<Key<*>, Any?> {
                    return seedData + mapOf(seedMapEntry(Optional.of(pathPattern)))
                }
            }
        }
    }
}

@Singleton
private class MiskCurrentRequestInformationExtractor @Inject constructor(
    private val request: ActionScopedOptional<HttpServletRequest>,
) : CurrentRequestInformationExtractor {
    override fun extractOrNull(): RequestInformation? {
        val httpRequest = request.getIfInScope() ?: return null
        val headerNames = httpRequest.headerNames?.toList().orEmpty()
        val headers = headerNames.associateWith { name ->
            httpRequest.getHeaders(name)?.toList().orEmpty()
        }
        return RequestInformationBuilder.fromRawRequest(
            method = httpRequest.method,
            rawRequestUrl = httpRequest.requestURL.toString(),
            queryString = httpRequest.queryString,
            remoteAddr = runCatching { httpRequest.remoteAddr }.getOrNull(),
            headers = headers,
            cookies = httpRequest.cookies?.map { RequestCookie(name = it.name, value = it.value.orEmpty()) }.orEmpty(),
        )
    }
}
