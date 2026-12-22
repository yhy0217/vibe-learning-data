package com.faire.misk.common

import com.faire.common.test.PostStartupStateCapture
import com.faire.common.test.TestSetupTeardownHook
import com.faire.persistence.HibernateEventListeners
import com.faire.test.ResettableFakeResetHook
import com.google.inject.Injector
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.SessionFactory
import org.hibernate.internal.SessionFactoryImpl

@Singleton
internal class ReusedInjectorStateResetHook @Inject constructor(
    private val injector: Injector,
    private val postStartupStateCaptures: Set<PostStartupStateCapture>,
    private val resettableFakeResetHook: ResettableFakeResetHook,
) : TestSetupTeardownHook {
    private var hasRunForInjector = false

    override fun before() {
        if (hasRunForInjector) {
            reRegisterHibernateListeners()
            resettableFakeResetHook.before()
        } else {
            for (postStartupStateCapture in postStartupStateCaptures) { postStartupStateCapture.captureInitialStateIfNeeded() }
            hasRunForInjector = true
        }
    }

    override fun after() = Unit

    private fun reRegisterHibernateListeners() {
        val listeners = injector.getExistingBinding(Key.get(HibernateEventListeners::class.java)) ?: return
        val sessionFactory = injector.getExistingBinding(Key.get(SessionFactory::class.java)) ?: return
        listeners.provider.get().register(sessionFactory.provider.get() as SessionFactoryImpl, overwrite = true)
    }
}
