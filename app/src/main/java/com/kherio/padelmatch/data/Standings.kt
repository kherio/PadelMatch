package com.kherio.padelmatch.data

/**
 * Clasificación: primero por puntos totales y, a igualdad de puntos, por los
 * criterios de desempate elegidos para el torneo, en su orden. Los jugadores
 * dados de baja van al final.
 */
object Standings {

    fun rank(tournament: Tournament): List<Player> {
        val (active, out) = tournament.players.partition { !it.withdrawn }
        return order(tournament, active) + order(tournament, out)
    }

    private fun order(tournament: Tournament, players: List<Player>): List<Player> {
        if (players.isEmpty()) return players
        val matches = tournament.rounds.flatMap { it.matches }.filter { it.isFinished }
        val wins = HashMap<String, Int>()
        val diff = HashMap<String, Int>()
        for (m in matches) {
            val s1 = m.score1 ?: continue
            val s2 = m.score2 ?: continue
            for (id in listOf(m.team1.player1Id, m.team1.player2Id)) {
                diff[id] = (diff[id] ?: 0) + s1 - s2
                if (s1 > s2) wins[id] = (wins[id] ?: 0) + 1
            }
            for (id in listOf(m.team2.player1Id, m.team2.player2Id)) {
                diff[id] = (diff[id] ?: 0) + s2 - s1
                if (s2 > s1) wins[id] = (wins[id] ?: 0) + 1
            }
        }

        fun headToHead(group: List<Player>): Map<String, Int> {
            val ids = group.map { it.id }.toSet()
            val net = HashMap<String, Int>()
            for (m in matches) {
                val s1 = m.score1 ?: continue
                val s2 = m.score2 ?: continue
                for (a in listOf(m.team1.player1Id, m.team1.player2Id)) for (b in listOf(m.team2.player1Id, m.team2.player2Id)) {
                    if (a in ids && b in ids) {
                        net[a] = (net[a] ?: 0) + s1 - s2
                        net[b] = (net[b] ?: 0) + s2 - s1
                    }
                }
            }
            return net
        }

        var groups: List<List<Player>> = players.groupBy { it.totalPoints }
            .toSortedMap(compareByDescending { it })
            .values.toList()
        for (criterion in tournament.effectiveTiebreaks) {
            groups = groups.flatMap { group ->
                if (group.size < 2) listOf(group)
                else {
                    val key: Map<String, Int> = when (criterion) {
                        Tiebreak.GANADOS -> wins
                        Tiebreak.DIFERENCIA -> diff
                        Tiebreak.DIRECTO -> headToHead(group)
                    }
                    group.groupBy { key[it.id] ?: 0 }
                        .toSortedMap(compareByDescending { it })
                        .values.toList()
                }
            }
        }
        return groups.flatMap { g -> g.sortedBy { it.name.lowercase() } }
    }
}
