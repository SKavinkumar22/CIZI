package com.cizi.assistant.domain

/** Holds one destructive intent until an explicit yes or no reply arrives. */
class DestructiveConfirmation {
    private var pending: PlanCommand? = null

    fun stage(command: PlanCommand) {
        require(command is PlanCommand.DeleteTask || command is PlanCommand.CancelAlarm)
        pending = command
    }

    fun resolve(reply: String): Resolution {
        val command = pending ?: return Resolution.None
        return when (reply.trim().lowercase()) {
            "confirm", "yes", "yes delete", "yes cancel" -> {
                pending = null
                Resolution.Confirmed(command)
            }
            "cancel", "no", "keep it", "never mind" -> {
                pending = null
                Resolution.Cancelled
            }
            else -> Resolution.NeedsConfirmation
        }
    }

    fun hasPending() = pending != null
    fun clear() { pending = null }

    sealed interface Resolution {
        data class Confirmed(val command: PlanCommand) : Resolution
        data object Cancelled : Resolution
        data object NeedsConfirmation : Resolution
        data object None : Resolution
    }
}
