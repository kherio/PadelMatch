package com.kherio.padelmatch.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.NavigateBefore
import androidx.compose.material.icons.filled.NavigateNext
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kherio.padelmatch.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TournamentScreen(
    tournamentId: String,
    repository: TournamentRepository,
    onBack: () -> Unit,
    onTournamentFinished: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var tournament by remember { mutableStateOf<Tournament?>(null) }
    var tab by remember { mutableStateOf(0) } // 0 = ronda, 1 = todas las rondas, 2 = clasificación
    var selectedRound by remember { mutableStateOf<Int?>(null) } // null = seguir la ronda actual
    var showFinishDialog by remember { mutableStateOf(false) }
    var showPlayersDialog by remember { mutableStateOf(false) }
    var playerToRemove by remember { mutableStateOf<Player?>(null) }

    LaunchedEffect(tournamentId) {
        val loaded = repository.getById(tournamentId)
        if (loaded == null) return@LaunchedEffect
        var updated: Tournament = loaded
        if (updated.rounds.isEmpty()) generateFirstRound(updated)?.let { updated = it }
        if (!updated.isFinished) {
            val base = updated
            updated = withContext(Dispatchers.Default) {
                PairingEngine.recomputeTotals(PairingEngine.generateAllRounds(base))
            }
        }
        if (updated != loaded) repository.save(updated)
        tournament = updated
    }

    val t = tournament ?: return

    fun persist(updated: Tournament) {
        tournament = updated
        scope.launch { repository.save(updated) }
    }

    val rounds = t.rounds
    val currentIdx = rounds.indexOfFirst { r -> !r.matches.all { it.isFinished } }
        .let { if (it == -1) rounds.lastIndex else it }
    val shownIdx = (selectedRound ?: currentIdx).coerceIn(0, maxOf(0, rounds.lastIndex))

    fun updateScore(match: MatchResult, s1: Int?, s2: Int?) {
        // Al empezar a puntuar se deja de seguir la ronda actual para que la pantalla no salte sola.
        if (selectedRound == null) selectedRound = shownIdx
        val updatedRounds = t.rounds.map { round ->
            if (round.matches.none { it.id == match.id }) round
            else round.copy(matches = round.matches.map {
                if (it.id == match.id) it.copy(score1 = s1, score2 = s2) else it
            })
        }
        persist(PairingEngine.recomputeTotals(t.copy(rounds = updatedRounds)))
    }

    /** Genera la ronda siguiente con la clasificación actual (también si la actual no ha terminado). */
    fun generateNextRound() {
        val next = PairingEngine.nextRound(t)
        persist(t.copy(rounds = t.rounds + next))
        selectedRound = t.rounds.size
    }

    /** Los resultados ya se aplican a la clasificación según se introducen. */
    fun applyPendingResultsAndFinish() {
        val updated = PairingEngine.recomputeTotals(t)
        scope.launch {
            if (updated != t) {
                tournament = updated
                repository.save(updated)
            }
            onTournamentFinished(t.id)
        }
    }

    fun shareStandings() {
        val ranking = Standings.rank(t)
            .mapIndexed { i, p -> "${i + 1}. ${p.name}${if (p.withdrawn) " (baja)" else ""} — ${p.totalPoints} pts" }
            .joinToString("\n")
        val text = "🎾 ${t.name}\nRonda ${rounds.getOrNull(currentIdx)?.number ?: rounds.size}\n\nClasificación:\n$ranking"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir clasificación"))
    }

    if (showPlayersDialog) {
        ManagePlayersDialog(
            players = t.activePlayers,
            onAdd = { name ->
                selectedRound = null
                persist(PairingEngine.addPlayer(t, name))
            },
            onRemove = { playerToRemove = it },
            onDismiss = { showPlayersDialog = false }
        )
    }

    playerToRemove?.let { leaving ->
        AlertDialog(
            onDismissRequest = { playerToRemove = null },
            title = { Text("¿Dar de baja a ${leaving.name}?") },
            text = {
                Text(
                    "Se queda en la clasificación con los puntos que lleva, pero no jugará más rondas. " +
                        "Las rondas sin ningún resultado se vuelven a generar sin ${leaving.name}, y sus " +
                        "partidos sin jugar de rondas ya empezadas se quitan."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    playerToRemove = null
                    selectedRound = null
                    persist(PairingEngine.removePlayer(t, leaving.id))
                }) { Text("Dar de baja") }
            },
            dismissButton = { TextButton(onClick = { playerToRemove = null }) { Text("Cancelar") } }
        )
    }

    if (showFinishDialog) {
        AlertDialog(
            onDismissRequest = { showFinishDialog = false },
            icon = { Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("¿Finalizar torneo?") },
            text = { Text("Se cerrará la clasificación actual y se mostrará el podio final. Podrás seguir viendo los resultados después.") },
            confirmButton = {
                TextButton(onClick = {
                    showFinishDialog = false
                    applyPendingResultsAndFinish()
                }) { Text("Finalizar") }
            },
            dismissButton = {
                TextButton(onClick = { showFinishDialog = false }) { Text("Cancelar") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t.name, fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { showPlayersDialog = true }) {
                        Icon(Icons.Default.Groups, contentDescription = "Jugadores")
                    }
                    IconButton(onClick = { showFinishDialog = true }) {
                        Icon(
                            Icons.Default.EmojiEvents,
                            contentDescription = "Finalizar torneo",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .imePadding()
        ) {
            SegmentedTabs(
                selected = tab,
                onSelect = { tab = it },
                labels = listOf("Ronda", "Todas", "Clasificación")
            )

            if (tab == 0) {
                val currentRound = rounds.getOrNull(shownIdx)
                val roundRobinDone = remember(t) { PairingEngine.isComplete(t) }
                if (currentRound == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f).padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                IconButton(
                                    onClick = { selectedRound = shownIdx - 1 },
                                    enabled = shownIdx > 0,
                                    modifier = Modifier.size(36.dp)
                                ) { Icon(Icons.Default.NavigateBefore, contentDescription = "Ronda anterior") }
                                AnimatedContent(
                                    targetState = currentRound.number,
                                    transitionSpec = {
                                        (slideInHorizontally { it } + fadeIn()) togetherWith
                                            (slideOutHorizontally { -it } + fadeOut())
                                    },
                                    label = "roundNumber"
                                ) { number ->
                                    Text(
                                        PairingEngine.plannedRounds(t)
                                            ?.let { total -> "Ronda $number de $total" }
                                            ?: "Ronda $number",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                IconButton(
                                    onClick = { selectedRound = shownIdx + 1 },
                                    enabled = shownIdx < rounds.lastIndex,
                                    modifier = Modifier.size(36.dp)
                                ) { Icon(Icons.Default.NavigateNext, contentDescription = "Ronda siguiente") }
                                Spacer(Modifier.weight(1f))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        "A ${t.pointsTarget} puntos",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        if (shownIdx != currentIdx) {
                            item {
                                Text(
                                    if (shownIdx > currentIdx) "Ronda adelantada · la ronda en juego es la ${rounds[currentIdx].number}"
                                    else "Ronda anterior ya terminada",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        itemsIndexed(currentRound.matches, key = { _, m -> m.id }) { index, match ->
                            AnimatedVisibility(
                                visible = true,
                                enter = fadeIn(tween(300, delayMillis = index * 60)) +
                                    slideInVertically(tween(300, delayMillis = index * 60)) { it / 4 }
                            ) {
                                MatchCard(match, t.players, t.pointsTarget) { s1, s2 -> updateScore(match, s1, s2) }
                            }
                        }
                        if (currentRound.sittingOutPlayerIds.isNotEmpty()) {
                            item {
                                val names = currentRound.sittingOutPlayerIds
                                    .mapNotNull { id -> t.players.find { it.id == id }?.name }
                                    .joinToString(", ")
                                AnimatedVisibility(visible = true, enter = fadeIn() + expandVertically()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            "Descansan: $names",
                                            modifier = Modifier.padding(12.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(8.dp)) }
                    }
                    if (roundRobinDone) {
                        AnimatedVisibility(visible = true, enter = fadeIn() + expandVertically()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (t.durationMinutes > 0 && PairingEngine.roundsForDuration(t.durationMinutes, t.pointsTarget) <= rounds.size)
                                            "¡Tiempo cumplido! Se han jugado las rondas que caben en ${t.durationMinutes} min. Ya puedes finalizar el torneo."
                                        else "¡Torneo completo! Se han jugado todas las rondas sin repetir ninguna pareja. Ya puedes finalizar el torneo.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { shareStandings() },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f).height(50.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Compartir")
                        }
                        if (roundRobinDone) {
                            Button(
                                onClick = { showFinishDialog = true },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.weight(1f).height(50.dp)
                            ) {
                                Icon(Icons.Default.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Finalizar torneo", fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            val isLastShown = shownIdx >= rounds.lastIndex
                            val allGenerated = PairingEngine.allRoundsGenerated(t)
                            val shownFinished = currentRound.matches.all { it.isFinished }
                            val label: String
                            val enabled: Boolean
                            val action: () -> Unit
                            when {
                                !isLastShown -> {
                                    label = "Siguiente ronda"; enabled = true
                                    action = { selectedRound = shownIdx + 1 }
                                }
                                allGenerated -> {
                                    label = "Ir a la ronda ${rounds[currentIdx].number}"
                                    enabled = currentIdx != shownIdx
                                    action = { selectedRound = currentIdx }
                                }
                                else -> {
                                    label = if (shownFinished) "Siguiente ronda" else "Adelantar ronda"
                                    enabled = true
                                    action = { generateNextRound() }
                                }
                            }
                            Button(
                                onClick = action,
                                enabled = enabled,
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.weight(1f).height(50.dp)
                            ) {
                                Text(label, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Default.NavigateNext, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            } else if (tab == 1) {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(rounds, key = { _, r -> r.number }) { index, round ->
                        RoundOverviewCard(
                            round = round,
                            players = t.players,
                            total = PairingEngine.plannedRounds(t),
                            isCurrent = index == currentIdx,
                            onClick = { selectedRound = index; tab = 0 }
                        )
                    }
                }
            } else {
                val ranking = Standings.rank(t).map { if (it.withdrawn) it.copy(name = "${it.name} (baja)") else it }
                LazyColumn(
                    Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(ranking, key = { _, p -> p.id }) { index, p ->
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(tween(250, delayMillis = index * 50)) +
                                slideInHorizontally(tween(250, delayMillis = index * 50)) { it / 6 }
                        ) {
                            RankingRow(position = index + 1, player = p)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManagePlayersDialog(
    players: List<Player>,
    onAdd: (String) -> Unit,
    onRemove: (Player) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    val canRemove = players.size > 4
    fun submit() {
        val name = newName.trim()
        if (name.isNotEmpty()) {
            onAdd(name)
            newName = ""
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jugadores (${players.size})") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Los cambios valen desde la siguiente ronda. Las rondas sin resultados se vuelven a generar y " +
                        "el calendario deja de estar fijado: finaliza el torneo cuando quieras.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it.take(30) },
                        label = { Text("Nuevo jugador") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { submit() }, enabled = newName.isNotBlank()) { Text("Añadir") }
                }
                Spacer(Modifier.height(8.dp))
                players.forEach { p ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), maxLines = 1)
                        IconButton(onClick = { onRemove(p) }, enabled = canRemove) {
                            Icon(Icons.Default.Close, contentDescription = "Dar de baja a ${p.name}")
                        }
                    }
                }
                if (!canRemove) {
                    Text(
                        "Hacen falta al menos 4 jugadores.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } }
    )
}

@Composable
private fun RoundOverviewCard(
    round: TournamentRound,
    players: List<Player>,
    total: Int?,
    isCurrent: Boolean,
    onClick: () -> Unit
) {
    fun nameOf(id: String) = players.find { it.id == id }?.name ?: "?"
    val done = round.matches.isNotEmpty() && round.matches.all { it.isFinished }
    val started = round.matches.any { it.isFinished }
    val status = when {
        done -> "Terminada"
        isCurrent -> "En juego"
        started -> "Empezada"
        else -> "Pendiente"
    }
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (total != null) "Ronda ${round.number} de $total" else "Ronda ${round.number}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            round.matches.forEach { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "P${m.court}  ${nameOf(m.team1.player1Id)} y ${nameOf(m.team1.player2Id)}  vs  ${nameOf(m.team2.player1Id)} y ${nameOf(m.team2.player2Id)}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    if (m.isFinished) {
                        Spacer(Modifier.width(8.dp))
                        Text("${m.score1}–${m.score2}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (round.sittingOutPlayerIds.isNotEmpty()) {
                Text(
                    "Descansan: " + round.sittingOutPlayerIds.joinToString(", ") { nameOf(it) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SegmentedTabs(selected: Int, onSelect: (Int) -> Unit, labels: List<String>) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val isSelected = index == selected
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                label = "tabBg"
            )
            val fgColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                label = "tabFg"
            )
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(bgColor)
                    .clickableNoRipple { onSelect(index) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    fontWeight = FontWeight.SemiBold,
                    color = fgColor
                )
            }
        }
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier = composed {
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )
}

private fun generateFirstRound(t: Tournament): Tournament? {
    if (t.rounds.isNotEmpty()) return null
    val round = PairingEngine.nextRound(t)
    return t.copy(rounds = listOf(round))
}

@Composable
private fun MatchCard(match: MatchResult, players: List<Player>, pointsTarget: Int, onScoreChange: (Int?, Int?) -> Unit) {
    fun nameOf(id: String) = players.find { it.id == id }?.name ?: "?"

    var s1 by remember(match.id) { mutableStateOf(match.score1?.toString() ?: "") }
    var s2 by remember(match.id) { mutableStateOf(match.score2?.toString() ?: "") }

    val team1Winning = (s1.toIntOrNull() ?: -1) > (s2.toIntOrNull() ?: -1)
    val team2Winning = (s2.toIntOrNull() ?: -1) > (s1.toIntOrNull() ?: -1)

    val haptics = LocalHapticFeedback.current

    // Al fijar el marcador de un equipo, se completa el del otro para que la
    // suma siempre sea igual a la puntuación objetivo del torneo.
    fun setTeam1(value: Int) {
        val (a, b) = ScoreInput.complementary(value, pointsTarget)
        s1 = a.toString()
        s2 = b.toString()
        onScoreChange(a, b)
    }

    fun setTeam2(value: Int) {
        val (b, a) = ScoreInput.complementary(value, pointsTarget)
        s1 = a.toString()
        s2 = b.toString()
        onScoreChange(a, b)
    }

    // Texto tecleado en el campo numérico. Si se borra todo, el partido deja de
    // contar como terminado hasta que se vuelva a poner un marcador.
    fun onTeam1Text(raw: String) {
        val value = ScoreInput.parse(raw, pointsTarget)
        if (value == null) {
            s1 = ""
            onScoreChange(null, s2.toIntOrNull())
        } else {
            setTeam1(value)
        }
    }

    fun onTeam2Text(raw: String) {
        val value = ScoreInput.parse(raw, pointsTarget)
        if (value == null) {
            s2 = ""
            onScoreChange(s1.toIntOrNull(), null)
        } else {
            setTeam2(value)
        }
    }

    val cardElevation by animateDpAsState(
        targetValue = if (team1Winning || team2Winning) 6.dp else 2.dp,
        label = "matchCardElevation"
    )

    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = cardElevation)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        "Pista ${match.court}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamNames(
                    name1 = nameOf(match.team1.player1Id),
                    name2 = nameOf(match.team1.player2Id),
                    highlighted = team1Winning,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                ScoreStepper(
                    value = s1,
                    highlighted = team1Winning,
                    onMinus = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        setTeam1(ScoreInput.step(s1.toIntOrNull(), -1, pointsTarget))
                    },
                    onPlus = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        setTeam1(ScoreInput.step(s1.toIntOrNull(), +1, pointsTarget))
                    },
                    onTextChange = ::onTeam1Text
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    "VS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamNames(
                    name1 = nameOf(match.team2.player1Id),
                    name2 = nameOf(match.team2.player2Id),
                    highlighted = team2Winning,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                ScoreStepper(
                    value = s2,
                    highlighted = team2Winning,
                    onMinus = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        setTeam2(ScoreInput.step(s2.toIntOrNull(), -1, pointsTarget))
                    },
                    onPlus = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        setTeam2(ScoreInput.step(s2.toIntOrNull(), +1, pointsTarget))
                    },
                    onTextChange = ::onTeam2Text
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "Suma: ${(s1.toIntOrNull() ?: 0) + (s2.toIntOrNull() ?: 0)} / $pointsTarget",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

@Composable
private fun TeamNames(name1: String, name2: String, highlighted: Boolean, modifier: Modifier = Modifier) {
    val color by animateColorAsState(
        targetValue = if (highlighted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
        label = "teamNameColor"
    )
    Column(modifier) {
        Text(
            "$name1 / $name2",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
            color = color
        )
    }
}

/**
 * Marcador con botones − / + (un punto cada vez) y campo numérico: al tocar el
 * número se abre el teclado numérico del dispositivo para teclear el marcador.
 */
@Composable
private fun ScoreStepper(
    value: String,
    highlighted: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onTextChange: (String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val borderColor by animateColorAsState(
        targetValue = if (highlighted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
        label = "scoreFieldBorder"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = onMinus,
            modifier = Modifier.size(44.dp),
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp)
        ) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        OutlinedTextField(
            value = value,
            onValueChange = onTextChange,
            modifier = Modifier.width(68.dp),
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = borderColor
            )
        )
        Button(
            onClick = onPlus,
            modifier = Modifier.size(44.dp),
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp)
        ) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun RankingRow(position: Int, player: Player) {
    val medalColor = when (position) {
        1 -> androidx.compose.ui.graphics.Color(0xFFFFD700)
        2 -> androidx.compose.ui.graphics.Color(0xFFC0C0C0)
        3 -> androidx.compose.ui.graphics.Color(0xFFCD7F32)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val medalTextColor = if (position <= 3) androidx.compose.ui.graphics.Color.Black else MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = if (position <= 3) 3.dp else 1.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(medalColor),
                    contentAlignment = Alignment.Center
                ) {
                    if (position <= 3) {
                        Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = medalTextColor, modifier = Modifier.size(18.dp))
                    } else {
                        Text("$position", fontWeight = FontWeight.Bold, color = medalTextColor, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(player.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${player.totalPoints} pts", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("${player.gamesPlayed} PJ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
