package com.faire.carts.persistence

@Target(AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.RUNTIME)
internal annotation class RecomputeCartItemIssuesOnUpdate
