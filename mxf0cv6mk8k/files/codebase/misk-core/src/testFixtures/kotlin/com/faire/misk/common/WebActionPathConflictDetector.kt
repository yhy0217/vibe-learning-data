package com.faire.misk.common

import com.faire.misk.testers.dispatchMechanism
import com.faire.misk.testers.pathPattern
import com.faire.webserver.paths.HttpPathConflictDetector
import com.faire.webserver.paths.HttpPathConflictDetector.HttpPathEndpoint
import misk.web.DispatchMechanism
import misk.web.PathPattern
import misk.web.actions.WebActionEntry
import kotlin.reflect.KFunction
import kotlin.reflect.full.functions
import kotlin.reflect.jvm.javaMethod

object WebActionPathConflictDetector {
    private val miskOptions = HttpPathConflictDetector.Options(
        includeDuplicateRootRegexes = false,
        includeForeignRootShadowing = false,
        includeParametricRootPrefixShadowing = false,
    )

    fun detectConflicts(entries: Collection<WebActionEntry>): List<String> {
        val endpoints = mutableListOf<HttpPathEndpoint>()

        for (entry in entries.sortedBy { it.actionClass.qualifiedName }) {
            collectRoutes(entry, endpoints)
        }

        return HttpPathConflictDetector.detectConflicts(
            roots = listOf(),
            endpoints = endpoints,
            options = miskOptions,
        )
    }

    private fun collectRoutes(
        entry: WebActionEntry,
        endpoints: MutableList<HttpPathEndpoint>,
    ) {
        val pathPrefix = entry.url_path_prefix
        require(pathPrefix.isEmpty() || pathPrefix.last() == '/') {
            "url_path_prefix must end with '/': ${entry.actionClass.qualifiedName} ($pathPrefix)"
        }
        val effectivePrefix = pathPrefix.dropLast(1)
        val resourceId = entry.actionClass.qualifiedName
            ?: entry.actionClass.java.name
        val prefixRootSegments = HttpPathConflictDetector.pathSegments(effectivePrefix)

        for (function in entry.actionClass.functions) {
            val dispatchMechanism = function.dispatchMechanism ?: continue
            val methodPath = function.pathPattern?.pattern ?: continue
            val templatedPath = effectivePrefix + methodPath
            val methodId = methodIdentity(function)
            val segments = HttpPathConflictDetector.pathSegments(templatedPath)
            val regex = PathPattern.parse(templatedPath).regex.pattern()

            when (dispatchMechanism) {
                DispatchMechanism.GRPC -> {
                    if (function.isUnaryGrpc()) {
                        endpoints += HttpPathEndpoint(
                            resourceId = resourceId,
                            methodId = methodId,
                            httpMethod = DispatchMechanism.POST.name,
                            templatedPath = templatedPath,
                            regex = regex,
                            segments = segments,
                            rootSegments = prefixRootSegments,
                        )
                    }
                }
                else -> {
                    val endpoint = HttpPathEndpoint(
                        resourceId = resourceId,
                        methodId = methodId,
                        httpMethod = dispatchMechanism.name,
                        templatedPath = templatedPath,
                        regex = regex,
                        segments = segments,
                        rootSegments = prefixRootSegments,
                    )
                    endpoints += endpoint
                    if (dispatchMechanism == DispatchMechanism.GET) {
                        endpoints += endpoint.copy(httpMethod = HEAD_HTTP_METHOD)
                    }
                }
            }
        }
    }

    private fun methodIdentity(function: KFunction<*>): String {
        val javaMethod = function.javaMethod
        if (javaMethod != null) {
            return buildString {
                append(javaMethod.name)
                append('(')
                append(javaMethod.parameterTypes.joinToString(",") { it.name })
                append(')')
            }
        }
        return function.name
    }

    private fun KFunction<*>.isUnaryGrpc(): Boolean {
        return parameters.drop(1).size == 1
    }

    private const val HEAD_HTTP_METHOD = "HEAD"
}
