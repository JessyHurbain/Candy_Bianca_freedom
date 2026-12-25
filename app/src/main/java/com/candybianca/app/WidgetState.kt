package com.candybianca.app

/** Contenu du widget de l'écran d'accueil, calculé sans dépendance Android pour être testé. */
object WidgetState {

    data class Model(
        val title: String,
        val text: String,
        val remaining: String,
        val dot: String,
        val pause: Boolean,
        val stop: Boolean,
        val replay: Boolean,
    )

    const val DOT_OFFLINE = "offline"
    const val DOT_ACTIVE = "active"
    const val DOT_PAUSED = "paused"
    const val DOT_FINISHED = "finished"
    const val DOT_ERROR = "error"
    const val DOT_IDLE = "idle"

    fun model(
        online: Boolean,
        state: String?,
        monitorEnabled: Boolean,
        hasReplay: Boolean,
        title: String,
        text: String,
        remainingSeconds: Int?,
    ): Model {
        if (!monitorEnabled) {
            return Model(
                title = "Surveillance désactivée",
                text = "Activez la notification de fin de cycle dans ⚙",
                remaining = "",
                dot = DOT_OFFLINE,
                pause = false,
                stop = false,
                replay = false,
            )
        }
        if (state == null) {
            return Model("Surveillance active", "En attente d'un premier relevé", "", DOT_IDLE, false, false, false)
        }
        val remaining = if (online && state in Protocol.ACTIVE_STATES && remainingSeconds != null && remainingSeconds > 0) {
            formatHmMin(remainingSeconds).takeIf { it != "—" } ?: ""
        } else {
            ""
        }
        val commands = QuickActions.ongoingCommands(online, state)
        val dot = when {
            !online -> DOT_OFFLINE
            state == "paused" -> DOT_PAUSED
            state in Protocol.ACTIVE_STATES -> DOT_ACTIVE
            state == "finished" -> DOT_FINISHED
            state == "error" -> DOT_ERROR
            else -> DOT_IDLE
        }
        val replay = online && hasReplay && state !in Protocol.ACTIVE_STATES
        return Model(
            title = title,
            text = text,
            remaining = remaining,
            dot = dot,
            pause = QuickActions.PAUSE in commands,
            stop = QuickActions.STOP in commands,
            replay = replay,
        )
    }
}
