package com.faire.core.event

internal object EventConsumerNameResolver {

    fun <P : EventConsumerProvider<*>> resolve(
        providers: Collection<P>,
        consumerName: String,
    ): List<P> {
        val exactMatches = providers.filter { it.consumerType.name == consumerName }
        if (exactMatches.isNotEmpty()) {
            return exactMatches
        }

        val simpleName = consumerName.substringAfterLast('.').substringAfterLast('$')
        if (simpleName.isEmpty()) {
            return listOf()
        }

        val simpleNameMatches = providers.filter { it.consumerType.simpleName == simpleName }
        return if (simpleNameMatches.map { it.consumerType }.distinct().size == 1) {
            simpleNameMatches
        } else {
            listOf()
        }
    }
}
