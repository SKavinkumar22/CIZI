package com.cizi.assistant

import com.cizi.assistant.gmail.*
import org.junit.Assert.*
import org.junit.Test

class GmailApiTest {
    @Test fun fetchUsesReadonlyEndpointsAndBoundsMessageReads() {
        val seen = mutableListOf<String>()
        val transport = GmailTransport { url, token ->
            assertEquals("synthetic-token", token)
            seen += url
            if (url.contains("messages?q=")) """{"resultSizeEstimate":42,"messages":[{"id":"m-1"},{"id":"m-2"}]}"""
            else if (url.contains("m-1")) """{"id":"m-1","internalDate":"1000","labelIds":["UNREAD"],"snippet":"Please reply by Friday","payload":{"headers":[{"name":"From","value":"People Team <hr@accenture.com>"},{"name":"Subject","value":"Interview invitation"}]}}"""
            else """{"id":"m-2","internalDate":"2000","labelIds":["UNREAD"],"snippet":"Community discussion","payload":{"headers":[{"name":"From","value":"Reddit <mail@reddit.com>"},{"name":"Subject","value":"Onboarding rumour"}]}}"""
        }
        val result = GmailApiClient(transport).fetchUnread("synthetic-token", 2)
        assertEquals(2, result.scannedCount)
        assertEquals(42, result.unreadEstimate)
        assertEquals(MailPriority.CRITICAL, GmailPolicy.classify(result.messages[0]).priority)
        assertEquals(MailPriority.ROUTINE, GmailPolicy.classify(result.messages[1]).priority)
        assertTrue(seen.all { it.startsWith("https://gmail.googleapis.com/gmail/v1/users/me/messages") })
        assertTrue(seen.drop(1).all { "format=metadata" in it })
        assertEquals(3, seen.size)
    }

    @Test fun malformedOrMissingEmailDataDoesNotInventMessages() {
        val empty = GmailApiClient(GmailTransport { _, _ -> """{"resultSizeEstimate":0}""" }).fetchUnread("token")
        assertEquals(0, empty.scannedCount)
        try {
            GmailApiClient(GmailTransport { _, _ -> "not-json" }).fetchUnread("token")
            fail("Malformed Gmail JSON must fail")
        } catch (error: GmailFailure) {
            assertEquals(GmailFailure.Kind.MALFORMED_RESPONSE, error.kind)
            assertFalse(error.message.orEmpty().contains("not-json"))
        }
    }

    @Test fun onlyVerifiedEmployerDomainsReceiveOfficialClassification() {
        assertTrue(OfficialSenderPolicy.isVerifiedEmployerDomain("accenture.com"))
        assertTrue(OfficialSenderPolicy.isVerifiedEmployerDomain("mail.accenture.com"))
        assertFalse(OfficialSenderPolicy.isVerifiedEmployerDomain("accenture.com.attacker.test"))
        assertFalse(OfficialSenderPolicy.isVerifiedEmployerDomain("reddit.com"))
    }
}
