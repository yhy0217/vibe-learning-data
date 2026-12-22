package com.faire.misk.testers

import com.squareup.wire.WireRpc
import misk.web.ConnectWebSocket
import misk.web.Delete
import misk.web.DispatchMechanism
import misk.web.Get
import misk.web.Patch
import misk.web.PathPattern
import misk.web.Post
import misk.web.Put
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.memberFunctions

/**
 * Gets the dispatch mechanism for a function, checking both direct annotations and inherited annotations
 * from interfaces or superclasses.
 */
internal val KFunction<*>.dispatchMechanism: DispatchMechanism?
    get() {
        val dispatchMechanisms = mapOf(
            findAnnotationIncludingOverridden<Get>() to DispatchMechanism.GET,
            findAnnotationIncludingOverridden<Post>() to DispatchMechanism.POST,
            findAnnotationIncludingOverridden<Patch>() to DispatchMechanism.PATCH,
            findAnnotationIncludingOverridden<Put>() to DispatchMechanism.PUT,
            findAnnotationIncludingOverridden<Delete>() to DispatchMechanism.DELETE,
            findAnnotationIncludingOverridden<ConnectWebSocket>() to DispatchMechanism.WEBSOCKET,
            findAnnotationIncludingOverridden<WireRpc>() to DispatchMechanism.GRPC,
        ).filterKeys { it != null }

        check(dispatchMechanisms.size <= 1) {
            "${this.name} can have at most one dispatch mechanism, was $dispatchMechanisms"
        }
        return dispatchMechanisms.values.singleOrNull()
    }

/**
 * Gets the path pattern for a function, checking both direct annotations and inherited annotations
 * from interfaces or superclasses.
 * This isn't quite right because it doesn't take into account a path prefix but for now it's okay.
 */
internal val KFunction<*>.pathPattern: PathPattern?
    get() {
        val pathPatterns = listOfNotNull(
            findAnnotationIncludingOverridden<Get>()?.pathPattern,
            findAnnotationIncludingOverridden<Post>()?.pathPattern,
            findAnnotationIncludingOverridden<Patch>()?.pathPattern,
            findAnnotationIncludingOverridden<Put>()?.pathPattern,
            findAnnotationIncludingOverridden<Delete>()?.pathPattern,
            findAnnotationIncludingOverridden<ConnectWebSocket>()?.pathPattern,
            findAnnotationIncludingOverridden<WireRpc>()?.path,
        )

        check(pathPatterns.size <= 1) {
            "${this.name} can have at most 1 pathPatterns, but instead it had ${pathPatterns.size} ($pathPatterns)"
        }
        return pathPatterns.singleOrNull()?.let { PathPattern.parse(it) }
    }

/**
 * Finds an annotation on this function, or on any overridden function from interfaces or superclasses.
 * This is needed because annotations are not inherited in Kotlin, but for things like @WireRpc on generated
 * interface methods, we need to check the interface method that this implementation overrides.
 */
private inline fun <reified T : Annotation> KFunction<*>.findAnnotationIncludingOverridden(): T? {
    // First check the function itself
    val annotation = findAnnotation<T>()
    if (annotation != null) return annotation

    // Then check all interfaces and superclasses for methods with the same signature
    val functionName = this.name
    val parameterTypes = this.parameters.drop(1).map { it.type } // drop the receiver parameter

    // Get the class that contains this function from the instance parameter (receiver)
    val containingClass = this.parameters.firstOrNull()?.type?.classifier as? KClass<*>
        ?: return null

    // Check all superclasses and interfaces (supertypes includes both)
    val allSuperTypes = containingClass.supertypes.mapNotNull { it.classifier as? KClass<*> }

    for (superType in allSuperTypes) {
        val matchingFunction = superType.memberFunctions.firstOrNull { function ->
            function.name == functionName &&
                function.parameters.drop(1).map { it.type } == parameterTypes
        }
        val parentAnnotation = matchingFunction?.findAnnotation<T>()
        if (parentAnnotation != null) return parentAnnotation
    }

    return null
}
