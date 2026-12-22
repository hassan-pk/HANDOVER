package com.handover.feature.auth

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakePendingInviteStore
import com.handover.feature.auth.invite.InviteCodeError
import com.handover.feature.auth.invite.InviteCodeViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class InviteCodeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val token = "AbCdEfGhIjKlMnOpQrStUvWxYz012345"
    private val store = FakePendingInviteStore()
    private val vm by lazy { InviteCodeViewModel(store) }

    @Test
    fun `a code or a link becomes the waiting invitation`() {
        vm.code.setTextAndPlaceCursorAtEnd(" https://web.example/invite/$token ")
        vm.submit()
        assertNull(vm.error.value)
        assertEquals(token, store.token.value)
    }

    @Test
    fun `the whole shared message is enough`() {
        vm.code.setTextAndPlaceCursorAtEnd("Open this link:\nhttps://web.example/invite/$token\n\nOr paste this code:\n$token\n\nIt expires on Jan 5.")
        vm.submit()
        assertNull(vm.error.value)
        assertEquals(token, store.token.value)
    }

    @Test
    fun `nothing and junk are explained`() {
        vm.submit()
        assertEquals(InviteCodeError.Required, vm.error.value)
        vm.code.setTextAndPlaceCursorAtEnd("hello")
        vm.submit()
        assertEquals(InviteCodeError.Invalid, vm.error.value)
        assertNull(store.token.value)
    }
}
