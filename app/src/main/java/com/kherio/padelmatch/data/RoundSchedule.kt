package com.kherio.padelmatch.data

import kotlin.math.abs

/**
 * Calendario "todos con todos" por el método del círculo.
 *
 * Para un número PAR de participantes devuelve size-1 emparejamientos
 * perfectos (uno por ronda) tales que cada pareja posible aparece EXACTAMENTE
 * una vez en todo el calendario. Usar los emparejamientos en cualquier orden
 * garantiza que ninguna pareja se repite.
 */
object RoundRobinSchedule {

    fun matchings(size: Int): List<List<Pair<Int, Int>>> {
        require(size >= 2 && size % 2 == 0) { "El tamaño debe ser par" }
        val ring = size - 1          // participantes que giran: 0..size-2
        val fixed = size - 1         // el que se queda fijo
        return (0 until ring).map { k ->
            buildList {
                add(k to fixed)
                for (j in 1..(size - 2) / 2) {
                    add(((k + j) % ring) to (((k - j) % ring + ring) % ring))
                }
            }
        }
    }
}

/**
 * Generación de rondas para AMERICANO y AMERICANO_COMPETITIVO a partir de un
 * calendario del método del círculo.
 *
 * - Los jugadores se ordenan por id (aleatorio, estable) y se numeran; con
 *   número impar se añade un jugador fantasma (quien le toque descansa).
 * - Cada ronda usa UN emparejamiento del calendario que aún no se haya usado,
 *   así que ninguna pareja se repite nunca. El torneo dura size-1 rondas
 *   (n-1 con n par, n con n impar).
 * - Entre los emparejamientos que quedan se elige el mejor:
 *     1. Descansos justos (descansan quienes más partidos llevan).
 *     2. Competitivo: las parejas que se enfrentan tienen la puntuación
 *        conjunta lo más cercana posible. Americano: se reparten los rivales
 *        para que nadie se enfrente siempre a los mismos.
 * - Es "sin estado": todo se deduce de las rondas ya generadas. Si el
 *   historial no encaja con este calendario (torneo empezado con una versión
 *   anterior), [of] devuelve null y se usa el motor anterior.
 */
internal class RoundSchedule private constructor(
    private val tournament: Tournament,
    private val players: List<Player>,
    private val size: Int,
    private val matchings: List<List<Pair<Int, Int>>>,
    val used: Set<Int>
) {
    val totalRounds: Int get() = size - 1

    companion object {
        /** Máximo de parejas en un grupo para buscar el cruce óptimo exacto. */
        private const val EXACT_GROUPING_LIMIT = 14

        /**
         * null si el torneo no encaja con el calendario. [extraRound] es una
         * ronda que aún no está en el torneo (se cuenta como jugada).
         */
        fun of(tournament: Tournament, extraRound: TournamentRound? = null): RoundSchedule? {
            if (tournament.format == TournamentFormat.MEXICANO) return null
            val players = tournament.players.sortedBy { it.id }
            val n = players.size
            if (n < 4) return null
            val size = if (n % 2 == 0) n else n + 1
            val matchings = RoundRobinSchedule.matchings(size)

            val matchingOfPair = HashMap<String, Int>()
            matchings.forEachIndexed { k, pairs ->
                for ((a, b) in pairs) {
                    if (a < n && b < n) matchingOfPair[pairKey(players[a].id, players[b].id)] = k
                }
            }

            val used = HashSet<Int>()
            val rounds = (tournament.rounds + listOfNotNull(extraRound)).distinctBy { it.number }
            for (round in rounds) {
                var index = -1
                for (match in round.matches) {
                    for (team in listOf(match.team1, match.team2)) {
                        val k = matchingOfPair[pairKey(team.player1Id, team.player2Id)] ?: return null
                        if (index == -1) index = k else if (index != k) return null
                    }
                }
                if (index == -1) continue
                if (!used.add(index)) return null
            }
            return RoundSchedule(tournament, players, size, matchings, used)
        }
    }

    /** Siguiente ronda, o null si ya se usaron todos los emparejamientos. */
    fun nextRound(): TournamentRound? {
        val n = players.size
        val matchCount = minOf(tournament.courts, n / 4)
        val unused = (0 until size - 1).filter { it !in used }
        if (unused.isEmpty() || matchCount == 0) return null
        val competitive = tournament.format == TournamentFormat.AMERICANO_COMPETITIVO

        // Partidos jugados (los generados cuentan aunque no tengan resultado) y veces que se han enfrentado.
        val games = HashMap<String, Int>()
        val meets = HashMap<String, Int>()
        for (round in tournament.rounds) for (m in round.matches) {
            val a = listOf(m.team1.player1Id, m.team1.player2Id)
            val b = listOf(m.team2.player1Id, m.team2.player2Id)
            for (id in a + b) games[id] = (games[id] ?: 0) + 1
            for (x in a) for (y in b) {
                val k = pairKey(x, y)
                meets[k] = (meets[k] ?: 0) + 1
            }
        }
        fun gamesOf(p: Player) = games[p.id] ?: 0

        var best: Candidate? = null
        for (k in unused.shuffled()) {
            val candidate = evaluate(k, matchCount, competitive, ::gamesOf, meets)
            if (best == null || candidate.isBetterThan(best)) best = candidate
        }
        val chosen = best!!

        val ordered = if (competitive) chosen.matches.sortedByDescending { it.strength }
        else chosen.matches.shuffled()

        val matches = ordered.mapIndexed { i, m ->
            MatchResult(court = i + 1, team1 = m.team1, team2 = m.team2)
        }
        val playing = matches.flatMap {
            listOf(it.team1.player1Id, it.team1.player2Id, it.team2.player1Id, it.team2.player2Id)
        }.toSet()

        return TournamentRound(
            number = tournament.rounds.size + 1,
            matches = matches,
            sittingOutPlayerIds = players.map { it.id }.filter { it !in playing }
        )
    }

    private class PlannedMatch(val team1: TeamPairing, val team2: TeamPairing, val strength: Int)

    private class Candidate(
        val fairness: Long,       // menor = mejor (descansan quienes más han jugado)
        val closeness: Long,      // menor = mejor
        val matches: List<PlannedMatch>
    ) {
        fun isBetterThan(other: Candidate): Boolean =
            fairness < other.fairness || (fairness == other.fairness && closeness < other.closeness)
    }

    private fun evaluate(
        k: Int,
        matchCount: Int,
        competitive: Boolean,
        gamesOf: (Player) -> Int,
        meets: Map<String, Int>
    ): Candidate {
        val n = players.size
        val pairs = matchings[k]
        val real = pairs.filter { (a, b) -> a < n && b < n }.map { (a, b) -> players[a] to players[b] }
        val ghostPartner = pairs.firstOrNull { (a, b) -> (a < n) != (b < n) }
            ?.let { (a, b) -> players[if (a < n) a else b] }

        // Descansan las parejas con más partidos acumulados (el resto juega).
        val benchCount = real.size - 2 * matchCount
        val byGames = real.shuffled().sortedByDescending { gamesOf(it.first) + gamesOf(it.second) }
        val benched = byGames.take(benchCount)
        val playing = byGames.drop(benchCount)

        val sitters = benched.flatMap { listOf(it.first, it.second) } + listOfNotNull(ghostPartner)
        val fairness = -sitters.sumOf { gamesOf(it).toLong() }

        val strengths = playing.map { it.first.totalPoints + it.second.totalPoints }

        fun cost(i: Int, j: Int): Long {
            var opponents = 0L
            for (a in listOf(playing[i].first, playing[i].second))
                for (b in listOf(playing[j].first, playing[j].second)) {
                    val m = (meets[pairKey(a.id, b.id)] ?: 0).toLong()
                    opponents += m * m
                }
            return if (competitive) abs(strengths[i] - strengths[j]).toLong() * 1000 + opponents else opponents
        }

        val grouping = groupPairs(playing.size, ::cost, if (competitive) strengths else null)
        val matches = grouping.map { (i, j) ->
            PlannedMatch(
                TeamPairing(playing[i].first.id, playing[i].second.id),
                TeamPairing(playing[j].first.id, playing[j].second.id),
                strengths[i] + strengths[j]
            )
        }
        val closeness = grouping.sumOf { (i, j) -> cost(i, j) }
        return Candidate(fairness, closeness, matches)
    }

    /**
     * Empareja las [count] parejas de dos en dos (cada grupo es un partido)
     * minimizando el coste total. Exacto por programación dinámica hasta
     * [EXACT_GROUPING_LIMIT] parejas; por encima, parejas contiguas por nivel.
     */
    private fun groupPairs(
        count: Int,
        cost: (Int, Int) -> Long,
        strengths: List<Int>?
    ): List<Pair<Int, Int>> {
        if (count == 0) return emptyList()
        if (count > EXACT_GROUPING_LIMIT) {
            val order = if (strengths != null) (0 until count).sortedByDescending { strengths[it] }
            else (0 until count).shuffled()
            return order.chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }
        }
        val full = (1 shl count) - 1
        val inf = Long.MAX_VALUE / 4
        val dp = LongArray(1 shl count) { inf }
        val from = IntArray(1 shl count)
        val pick = IntArray(1 shl count)      // i * 32 + j de la última pareja de grupo añadida
        dp[0] = 0
        for (mask in 0 until full) {
            if (dp[mask] >= inf) continue
            val i = Integer.numberOfTrailingZeros(mask.inv())
            if (i >= count) continue
            for (j in i + 1 until count) {
                if (mask and (1 shl j) != 0) continue
                val next = mask or (1 shl i) or (1 shl j)
                val c = dp[mask] + cost(i, j)
                if (c < dp[next]) { dp[next] = c; from[next] = mask; pick[next] = i * 32 + j }
            }
        }
        val result = mutableListOf<Pair<Int, Int>>()
        var mask = full
        while (mask != 0) {
            result.add((pick[mask] / 32) to (pick[mask] % 32))
            mask = from[mask]
        }
        return result.reversed()
    }
}
