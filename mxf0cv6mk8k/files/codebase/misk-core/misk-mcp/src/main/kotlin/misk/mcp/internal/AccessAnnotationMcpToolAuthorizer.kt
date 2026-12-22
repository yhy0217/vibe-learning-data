/*
 * Copyright (C) Square, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Added for MCP per-tool access control; see misk-core/misk-mcp/README.md.
 */

package misk.mcp.internal

import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.logging.getLogger
import misk.mcp.McpTool
import misk.mcp.McpToolAuthorizer
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.Authenticated
import misk.security.authz.ExcludeFromAllowAnyService
import misk.security.authz.Unauthenticated
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.full.allSuperclasses
import kotlin.reflect.full.declaredFunctions

/**
 * Applies Misk access annotations on a tool's `handle`, as `AccessInterceptor` does for web actions.
 *
 * Upstream evaluates them with `misk.security.authz.AccessAnnotationPolicy` (cashapp/misk#4112). The pinned Misk lacks
 * it, and `MiskCaller.allowAll`, so this mirrors the pinned `AccessInterceptor` rules.
 */
@OptIn(ExperimentalMiskApi::class)
internal class AccessAnnotationMcpToolAuthorizer private constructor(
    entries: List<AccessAnnotationEntry>,
    private val excludeFromAllowAnyService: Set<String>,
) : McpToolAuthorizer {
    private val allowedServices: Set<String> = entries.flatMapTo(mutableSetOf()) { it.services }
    private val allowedCapabilities: Set<String> = entries.flatMapTo(mutableSetOf()) { it.capabilities }
    private val allowAnyService: Boolean = entries.any { it.allowAnyService }
    private val allowAnyUser: Boolean = entries.any { it.allowAnyUser }

    val deniesAll: Boolean =
        allowedServices.isEmpty() && allowedCapabilities.isEmpty() && !allowAnyService && !allowAnyUser

    override fun authorize(caller: MiskCaller?): McpToolAuthorizer.Decision =
        if (caller != null && isAuthorized(caller)) McpToolAuthorizer.Decision.ALLOW else McpToolAuthorizer.Decision.DENY

    private fun isAuthorized(caller: MiskCaller): Boolean {
        if (deniesAll) return false
        if (allowAnyService && caller.service != null && caller.service !in excludeFromAllowAnyService) return true
        if (allowAnyUser && caller.user != null) return true
        return caller.hasCapability(allowedCapabilities) || caller.isService(allowedServices)
    }

    @Singleton
    class Factory @Inject internal constructor(
        registeredEntries: Set<AccessAnnotationEntry>,
        @ExcludeFromAllowAnyService excludeFromAllowAnyService: Set<String>,
    ) : McpToolAuthorizer.Factory {
        private val entriesByAnnotation = registeredEntries.distinctBy { it.annotation }.associateBy { it.annotation }
        private val excludeFromAllowAnyService = excludeFromAllowAnyService.toSet()

        override fun create(tool: McpTool<*>, handle: KFunction<*>): McpToolAuthorizer? {
            val toolDescription = "MCP tool '${tool.name}' (${tool::class.qualifiedName})"
            validatePlacement(tool::class, handle, toolDescription)

            val entries = handle.annotations.mapNotNull { annotation ->
                when {
                    annotation is Authenticated -> annotation.toAccessAnnotationEntry()
                    annotation.annotationClass in entriesByAnnotation -> entriesByAnnotation.getValue(annotation.annotationClass)
                    annotation.isConventionalAccessAnnotation() ->
                        error(
                            "$toolDescription is annotated with @${annotation.annotationClass.qualifiedName}, but no " +
                                "AccessAnnotationEntry is registered for it. Register one with " +
                                "multibind<AccessAnnotationEntry>().toInstance(AccessAnnotationEntry<" +
                                "${annotation.annotationClass.simpleName}>(capabilities = ..., services = ...))",
                        )
                    else -> null
                }
            }
            check(entries.isEmpty() || handle.annotations.none { it is Unauthenticated }) {
                "$toolDescription is annotated with @${Unauthenticated::class.qualifiedName} and other access " +
                    "annotations. This is a contradiction."
            }
            if (entries.isEmpty()) return null

            val authorizer = AccessAnnotationMcpToolAuthorizer(entries, excludeFromAllowAnyService)
            if (authorizer.deniesAll) {
                logger.warn { "$toolDescription has an empty set of allowed services and capabilities. Access will be denied." }
            }
            return authorizer
        }

        /**
         * Fails on access annotations that would otherwise be ignored: on the class, on functions other than the `handle`
         * that MCP invokes, and on a superclass `handle` whose override drops them.
         */
        private fun validatePlacement(toolClass: KClass<*>, handle: KFunction<*>, toolDescription: String) {
            val handleIsAnnotated = handle.annotations.any { it.isAccessAnnotation() }
            val inputType = McpToolEntryPoint.inputType(toolClass)
            val userClasses =
                (listOf(toolClass) + toolClass.allSuperclasses).filterNot { it in McpToolEntryPoint.BASE_TOOL_CLASSES }
            for (clazz in userClasses) {
                val classAnnotation = clazz.annotations.firstOrNull { it.isAccessAnnotation() }
                check(classAnnotation == null) {
                    "$toolDescription has @${classAnnotation?.annotationClass?.simpleName} on ${clazz.qualifiedName}. " +
                        "MCP tool access annotations must be placed on handle()."
                }
                for (function in clazz.declaredFunctions) {
                    val annotation = function.annotations.firstOrNull { it.isAccessAnnotation() } ?: continue
                    val isInvokedHandle =
                        McpToolEntryPoint.isEntryPoint(function, inputType) &&
                            function.parameters.size == handle.parameters.size
                    check(isInvokedHandle) {
                        "$toolDescription has @${annotation.annotationClass.simpleName} on ${function.name}(). " +
                            "MCP tool access annotations must be placed on handle()."
                    }
                    check(handleIsAnnotated) {
                        "$toolDescription overrides handle() without access annotations, but " +
                            "${clazz.qualifiedName}.handle() has @${annotation.annotationClass.simpleName}. " +
                            "Annotations are not inherited: repeat them on the override, or annotate it with " +
                            "@${Unauthenticated::class.simpleName} to remove the restriction."
                    }
                }
            }
        }

        private fun Annotation.isAccessAnnotation(): Boolean =
            this is Authenticated ||
                this is Unauthenticated ||
                annotationClass in entriesByAnnotation ||
                isConventionalAccessAnnotation()

        private fun Annotation.isConventionalAccessAnnotation(): Boolean =
            annotationClass.simpleName?.endsWith(ACCESS_ANNOTATION_SUFFIX) == true

        private fun Authenticated.toAccessAnnotationEntry() =
            AccessAnnotationEntry(
                annotation = Authenticated::class,
                services = services.toList(),
                capabilities = capabilities.toList(),
                allowAnyService = allowAnyService,
                allowAnyUser = allowAnyUser,
            )
    }
}

private val logger = getLogger<AccessAnnotationMcpToolAuthorizer>()
private const val ACCESS_ANNOTATION_SUFFIX = "Access"
