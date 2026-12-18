package com.kherio.padelmatch.data

import java.util.UUID

enum class TournamentFormat {
    AMERICANO,
    AMERICANO_COMPETITIVO,
    MEXICANO
}

data class Player(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val totalPoints: Int = 0,
    val gamesPlayed: Int = 0,
    val withdrawn: Boolean = false // baja: ya no juega más rondas, pero conserva sus resultados
)

/** Criterios para desempatar a igualdad de puntos, en el orden en que se eligen. */
enum class Tiebreak(val label: String, val description: String) {
    GANADOS("Partidos ganados", "Más victorias"),
    DIRECTO("Enfrentamiento directo", "Quien gana más puntos en los partidos entre los empatados"),
    DIFERENCIA("Diferencia de puntos", "Puntos a favor menos en contra")
}

val DEFAULT_TIEBREAKS = listOf(Tiebreak.GANADOS, Tiebreak.DIRECTO, Tiebreak.DIFERENCIA)

// A team is just two player ids paired for one match
data class TeamPairing(
    val player1Id: String,
    val player2Id: String
)

data class MatchResult(
    val id: String = UUID.randomUUID().toString(),
    val court: Int,
    val team1: TeamPairing,
    val team2: TeamPairing,
    var score1: Int? = null,
    var score2: Int? = null
) {
    val isFinished: Boolean get() = score1 != null && score2 != null
}

data class TournamentRound(
    val number: Int,
    val matches: List<MatchResult>,
    val sittingOutPlayerIds: List<String> = emptyList()
)

data class Tournament(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val format: TournamentFormat,
    val courts: Int,
    val pointsTarget: Int = 21,
    val durationMinutes: Int = 0, // 0 = sin límite de tiempo
    val tiebreaks: List<Tiebreak>? = null, // null (torneos antiguos) = orden por defecto
    var players: List<Player>,
    var rounds: List<TournamentRound> = emptyList(),
    var pastPairHistory: Set<String> = emptySet(), // "id1|id2" pairs already used together
    var isFinished: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val effectiveTiebreaks: List<Tiebreak> get() = tiebreaks ?: DEFAULT_TIEBREAKS
    val activePlayers: List<Player> get() = players.filter { !it.withdrawn }
}

fun pairKey(a: String, b: String): String {
    val (x, y) = if (a < b) a to b else b to a
    return "$x|$y"
}
