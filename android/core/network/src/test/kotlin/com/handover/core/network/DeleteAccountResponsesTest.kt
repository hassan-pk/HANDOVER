package com.handover.core.network

import com.handover.core.network.model.DeleteAccountResponse
import com.handover.core.network.remote.DeleteAccountResponses
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeleteAccountResponsesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `409 carries the blockers`() {
        val body = """{"error":{"code":"OWNER_MUST_TRANSFER","message":"…"},"blockers":[
            {"code":"OWNER_MUST_TRANSFER","organization_id":"o1","organization_name":"Beta","detail":"Transfer first."}]}"""
        val response = DeleteAccountResponses.fromError(409, listOf(body), json) as DeleteAccountResponse.Blocked
        assertEquals("OWNER_MUST_TRANSFER", response.code)
        assertEquals("Beta", response.blockers.single().organizationName)
    }

    @Test
    fun `409 with an unreadable body is still a refusal`() {
        val response = DeleteAccountResponses.fromError(409, listOf("Conflict"), json)
        assertEquals(DeleteAccountResponse.Blocked(null, emptyList()), response)
    }

    @Test
    fun `deletion incomplete is recognised even after a prefix`() {
        val body = """Edge Function returned: {"error":{"code":"DELETION_INCOMPLETE","message":"retry"}}"""
        assertEquals(DeleteAccountResponse.Incomplete, DeleteAccountResponses.fromError(500, listOf("x", body), json))
    }

    @Test
    fun `other errors are left to the generic mapping`() {
        assertNull(DeleteAccountResponses.fromError(500, listOf("""{"error":{"code":"INTERNAL"}}"""), json))
        assertNull(DeleteAccountResponses.fromError(400, listOf("""{"error":{"code":"CONFIRMATION_REQUIRED"}}"""), json))
    }
}
