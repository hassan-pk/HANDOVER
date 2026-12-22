package com.handover.core.data.auth

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Deleting an account signs the user out, so the screen that did it is gone before it can say so.
 * This carries the news to the sign-in screen. Kept in memory: it matters only right afterwards.
 */
@Singleton
class AccountDeletedNotice @Inject constructor() {
    private val _isShown = MutableStateFlow(false)
    val isShown: StateFlow<Boolean> = _isShown.asStateFlow()

    fun show() {
        _isShown.value = true
    }

    fun dismiss() {
        _isShown.value = false
    }
}
