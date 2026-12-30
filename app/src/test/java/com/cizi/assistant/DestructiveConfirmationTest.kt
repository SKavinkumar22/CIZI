package com.cizi.assistant

import com.cizi.assistant.domain.DestructiveConfirmation
import com.cizi.assistant.domain.PlanCommand
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DestructiveConfirmationTest {
    private val command=PlanCommand.DeleteTask("synthetic",LocalDate.of(2026,12,29))

    @Test fun confirmationYieldsPendingCommandExactlyOnce() {
        val c=DestructiveConfirmation(); c.stage(command)
        assertEquals(DestructiveConfirmation.Resolution.Confirmed(command),c.resolve("confirm"))
        assertEquals(DestructiveConfirmation.Resolution.None,c.resolve("confirm"))
    }

    @Test fun cancellationClearsWithoutAuthorizingCommand() {
        val c=DestructiveConfirmation(); c.stage(command)
        assertEquals(DestructiveConfirmation.Resolution.Cancelled,c.resolve("cancel"))
        assertFalse(c.hasPending())
        assertEquals(DestructiveConfirmation.Resolution.None,c.resolve("confirm"))
    }

    @Test fun unrelatedInputCannotAuthorizeAndKeepsConfirmationPending() {
        val c=DestructiveConfirmation(); c.stage(command)
        assertEquals(DestructiveConfirmation.Resolution.NeedsConfirmation,c.resolve("show my schedule"))
        assertTrue(c.hasPending())
        assertEquals(DestructiveConfirmation.Resolution.Confirmed(command),c.resolve("yes"))
    }
}