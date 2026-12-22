package com.faire.layout.retailer_assistant

import com.faire.api.RuntimeTimeoutException
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Reason
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraphTimeoutException
import com.faire.producers.api.RunnableNodeTimeoutException
import kotlin.reflect.KClass

private const val MAX_CAUSE_DEPTH = 20

internal object RetailerAssistantFailingNodeResolver {
    const val RETAILER_NOT_FOUND_NODE = "retailer_not_found"
    const val GRAPH_TIMEOUT_NODE = "graph_timeout"
    const val UNKNOWN_NODE = "unknown"

    private val producerPrettyNamesByClassName: Map<String, String> =
        collectProducerPrettyNames(RetailerAssistantProductsAndBrandsProducerGraph::class)

    private val knownProducerPrettyNames: Set<String> = producerPrettyNamesByClassName.values.toSet()

    fun resolveFailingNode(failure: Throwable): String {
        val chain = generateSequence(failure) { it.cause }.take(MAX_CAUSE_DEPTH).toList()
        for (throwable in chain) {
            if (throwable is ProducerGraphTimeoutException) {
                return GRAPH_TIMEOUT_NODE
            }
            if (throwable is RunnableNodeTimeoutException) {
                val timedOutNode = throwable.message?.substringBefore(' ')
                if (timedOutNode != null && timedOutNode in knownProducerPrettyNames) {
                    return timedOutNode
                }
            }
        }
        for (throwable in chain) {
            for (frame in throwable.stackTrace) {
                val prettyName = producerPrettyNamesByClassName[frame.className]
                if (prettyName != null) {
                    return prettyName
                }
            }
        }
        return UNKNOWN_NODE
    }

    fun resolveReason(failure: Throwable): Reason {
        val isTimeout = generateSequence(failure) { it.cause }
            .take(MAX_CAUSE_DEPTH)
            .any { it is RuntimeTimeoutException }
        return if (isTimeout) Reason.TIMEOUT else Reason.FAILURE
    }

    private fun collectProducerPrettyNames(root: KClass<out Producer>): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val visited = mutableSetOf<KClass<out Producer>>()
        val queue = ArrayDeque<KClass<out Producer>>()
        queue.add(root)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            val javaClass = current.java
            if (!javaClass.isInterface) {
                val packagePrefix = javaClass.packageName.takeIf { it.isNotEmpty() }?.let { "$it." }.orEmpty()
                val prettyName = current.qualifiedName?.removePrefix(packagePrefix) ?: javaClass.simpleName
                result[javaClass.name] = prettyName
            }
            for (dependency in javaClass.getAnnotationsByType(Dependency::class.java)) {
                queue.add(dependency.producerKlass)
            }
        }

        return result
    }
}
