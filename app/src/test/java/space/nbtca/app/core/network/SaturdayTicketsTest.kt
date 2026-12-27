package space.nbtca.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaturdayTicketsTest {
    private val hidden = """{
        "eventId":1, "status":"accepted", "assignee":null, "isAssignee":true, "isOwner":false,
        "availableActions":["commit","drop","managePhotos","viewContact","viewDetail"]
    }"""
    private val detail = """{
        "eventId":1,"status":"accepted","logs":[{"action":"accept","description":"evidence"}],
        "photos":[{"url":"photo.jpg"}],"phone":"must not be displayed"
    }"""

    @Test fun hiddenAssigneeRetainsActionsWhileGettingEvidenceAndOnlyPreferredContact() {
        val requests = mutableListOf<String>()
        val ticket = loadTicketDetail("1", staff = true, authenticated = true) { path ->
            requests.add(path)
            Result.success(when (path) {
                "/events/1" -> hidden
                "/member/events/1" -> detail
                "/events/1/contact" -> """{"channel":"qq","value":"123456789"}"""
                else -> error(path)
            })
        }
        assertEquals(listOf("/events/1", "/member/events/1", "/events/1/contact"), requests)
        assertNull(ticket.memberName)
        assertTrue(ticket.canCommit && ticket.canDrop)
        assertFalse(ticket.canUpdate || ticket.canCancel)
        assertEquals("123456789", ticket.qq)
        assertEquals("", ticket.phone)
        assertEquals("evidence", ticket.timeline.single().detail)
        assertEquals(listOf("photo.jpg"), ticket.photos)
    }

    @Test fun ownerCanEditAndCancelAndUsesClientDetails() {
        val ticket = loadTicketDetail("4", staff = false, authenticated = true) { path ->
            Result.success(when (path) {
                "/events/4" -> """{"eventId":4,"status":"open","isOwner":true,
                    "availableActions":["update","cancel","viewDetail","viewContact"]}"""
                "/client/events/4" -> """{"eventId":4,"status":"open","photos":[]}"""
                "/events/4/contact" -> """{"channel":"phone","value":"5551234"}"""
                else -> error(path)
            })
        }
        assertTrue(ticket.canUpdate && ticket.canCancel)
        assertEquals("5551234", ticket.phone)
        assertEquals("", ticket.qq)
    }

    @Test fun reviewerNeverRequestsContactOrInfersAssignmentFromVisibleAlias() {
        val ticket = loadTicketDetail("1", staff = true, authenticated = true) { path ->
            Result.success(when (path) {
                "/events/1" -> """{"eventId":1,"assignee":{"userId":"worker","alias":"Alex","avatar":"a.png"},
                    "status":"committed","availableActions":["viewDetail","close","reject"]}"""
                "/member/events/1" -> detail.replace("accepted", "committed")
                else -> error(path)
            })
        }
        assertEquals("Alex", ticket.memberName)
        assertEquals("a.png", ticket.memberAvatar)
        assertFalse(ticket.canViewContact || ticket.canCommit || ticket.canDrop)
        assertTrue("close" in ticket.availableActions)
        assertEquals("", ticket.phone)
    }

    @Test fun deniedContactLeavesEvidenceAndActionsButNoInlineFallback() {
        val ticket = loadTicketDetail("1", staff = true, authenticated = true) { path ->
            when (path) {
                "/events/1" -> Result.success(hidden)
                "/member/events/1" -> Result.success(detail)
                "/events/1/contact" -> Result.failure(ApiException("Unavailable", 404))
                else -> error(path)
            }
        }
        assertTrue(ticket.canCommit)
        assertEquals("evidence", ticket.timeline.single().detail)
        assertEquals("", ticket.phone)
        assertEquals("", ticket.qq)
    }

    @Test fun qqOnlyEditPreservesHiddenPhoneAndPreferredChannel() {
        assertEquals(
            """{"problem":"Screen","model":"Laptop","phone":"","qq":"123456"}""",
            ticketUpdateBody("Screen", "Laptop", "", "123456")
        )
    }

    @Test fun visibleAssigneeWithNoAliasNeverDisplaysAnIdentifier() {
        val ticket = parseTicket("""{"eventId":1,"assignee":{"alias":" ","userId":"hidden"}}""")
        assertEquals("未设置昵称", ticket?.memberName)
    }

    @Test fun publicListIgnoresLegacyIdentifiersAndInlineContacts() {
        val ticket = parseTicketList("""[{"eventId":42,"id":"uuid","member":{"memberId":"1234567890"},
            "assignee":null,"clientId":7,"phone":"private","qq":"private","logs":[{"memberId":"1234567890"}]}]""").single()
        assertEquals("42", ticket.id)
        assertNull(ticket.memberName)
        assertTrue(ticket.timeline.single().operator.isEmpty())
        assertFalse(ticket.canCommit || ticket.canViewContact || ticket.canCancel)
        assertTrue(ticket.phone.isEmpty() && ticket.qq.isEmpty())
    }
}
