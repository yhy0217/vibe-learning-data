package com.faire.misk.mcp

import com.faire.capabilities.RequiredCapabilities
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.mcp.McpTool
import misk.mcp.McpToolAuthorizer
import kotlin.reflect.KClass
import kotlin.reflect.KClassifier
import kotlin.reflect.KFunction
import kotlin.reflect.KVisibility
import kotlin.reflect.full.allSuperclasses
import kotlin.reflect.full.allSupertypes
import kotlin.reflect.full.declaredFunctions
import kotlin.reflect.full.extensionReceiverParameter
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.valueParameters

/**
 * Enforces Faire's [FaireMcpTool] contract and method-level [RequiredCapabilities] annotation on MCP tool calls via
 * `misk-mcp`'s [McpToolAuthorizer] extension point.
 *
 * Every registered tool must extend [FaireMcpTool]. All capabilities declared on `execute` (unioning superclass and
 * subclass declarations) must be present in [MiskCaller.capabilities] for the call to be allowed. Every registered tool
 * remains visible in `tools/list`; unauthorized `tools/call` requests fail before input deserialization with a tool
 * error.
 */
@OptIn(ExperimentalMiskApi::class)
class RequiredCapabilitiesMcpToolAuthorizer internal constructor(
    internal val requiredCapabilities: Set<String>,
) : McpToolAuthorizer {
    init {
        require(requiredCapabilities.isNotEmpty()) {
            "requiredCapabilities must not be empty"
        }
    }

    override fun authorize(caller: MiskCaller?): McpToolAuthorizer.Decision {
        return if (caller != null && caller.capabilities.containsAll(requiredCapabilities)) {
            McpToolAuthorizer.Decision.ALLOW
        } else {
            McpToolAuthorizer.Decision.DENY
        }
    }

    @Singleton
    class Factory @Inject constructor() : McpToolAuthorizer.Factory {
        override fun create(tool: McpTool<*>, handle: KFunction<*>): McpToolAuthorizer? {
            require(tool is FaireMcpTool<*, *>) {
                "MCP tool '${tool.name}' (${tool::class.qualifiedName}) must extend FaireMcpTool"
            }
            val requiredCapabilities = extractRequiredCapabilities(tool::class)
            require(tool.readOnlyHint || requiredCapabilities.isNotEmpty()) {
                "Non-read-only MCP tool '${tool.name}' must declare @RequiredCapabilities on execute()"
            }
            if (requiredCapabilities.isEmpty()) return null

            return RequiredCapabilitiesMcpToolAuthorizer(requiredCapabilities)
        }
    }
}

private fun extractRequiredCapabilities(toolClass: KClass<out FaireMcpTool<*, *>>): Set<String> {
    val classChain = generateSequence<Class<*>>(toolClass.java) { it.superclass }
        .takeWhile { it != FaireMcpTool::class.java }
        .map { it.kotlin }
        .toList()
    val invokedExecute = classChain.firstNotNullOf { clazz ->
        val inputClassifier = clazz.faireMcpInputClassifier()
        clazz.declaredFunctions.singleOrNull { isDeclaredExecuteOverride(it, inputClassifier) }
    }
    val invokedExecuteIsAnnotated = invokedExecute.hasAnnotation<RequiredCapabilities>()
    val userClasses = (listOf(toolClass) + toolClass.allSuperclasses)
        .filterNot { FaireMcpTool::class.isSubclassOf(it) }

    val capabilities = linkedSetOf<String>()
    for (clazz in userClasses) {
        check(!clazz.hasAnnotation<RequiredCapabilities>()) {
            "@RequiredCapabilities on ${clazz.simpleName} must be placed on execute(), not on the class"
        }
        val inputClassifier = if (clazz.java.isInterface) null else clazz.faireMcpInputClassifier()
        for (function in clazz.declaredFunctions) {
            val annotation = function.findAnnotation<RequiredCapabilities>() ?: continue
            check(!clazz.java.isInterface && isDeclaredExecuteOverride(function, inputClassifier)) {
                "@RequiredCapabilities on ${clazz.simpleName}.${function.name}() must be placed on execute()"
            }
            check(invokedExecuteIsAnnotated) {
                "${toolClass.simpleName}.execute() drops @RequiredCapabilities from ${clazz.simpleName}"
            }
            check(annotation.requiredCapabilities.isNotEmpty()) {
                "@RequiredCapabilities on ${clazz.simpleName}.execute() must declare at least one capability"
            }
            annotation.requiredCapabilities.mapTo(capabilities) { it.name }
        }
    }
    return capabilities
}

private fun KClass<*>.faireMcpInputClassifier(): KClassifier? {
    return allSupertypes
        .firstOrNull { it.classifier == FaireMcpTool::class }
        ?.arguments
        ?.firstOrNull()
        ?.type
        ?.classifier
}

private fun isDeclaredExecuteOverride(function: KFunction<*>, inputClassifier: KClassifier?): Boolean {
    if (
        inputClassifier == null ||
        function.name != FaireMcpTool.EXECUTE_METHOD_NAME ||
        function.isSuspend ||
        function.visibility == KVisibility.PRIVATE ||
        function.extensionReceiverParameter != null ||
        function.typeParameters.isNotEmpty()
    ) {
        return false
    }
    val parameter = function.valueParameters.singleOrNull() ?: return false
    return parameter.type.classifier == inputClassifier
}
