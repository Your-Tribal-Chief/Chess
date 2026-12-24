package com.tribalchief.offlinearena.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tribalchief.offlinearena.core.ui.Arena
import com.tribalchief.offlinearena.core.ui.ArenaDialog
import com.tribalchief.offlinearena.core.ui.FrameInfo
import com.tribalchief.offlinearena.core.ui.tone
import com.tribalchief.offlinearena.domain.GameType
import com.tribalchief.offlinearena.domain.MatchSession
import com.tribalchief.offlinearena.domain.RulesText
import com.tribalchief.offlinearena.games.carrom.CarromScreen
import com.tribalchief.offlinearena.games.carrom.CarromShot
import com.tribalchief.offlinearena.games.carrom.CarromState
import com.tribalchief.offlinearena.games.chess.ChessAction
import com.tribalchief.offlinearena.games.chess.ChessScreen
import com.tribalchief.offlinearena.games.chess.ChessState
import com.tribalchief.offlinearena.games.ludo.LudoAction
import com.tribalchief.offlinearena.games.ludo.LudoScreen
import com.tribalchief.offlinearena.games.ludo.LudoState
import com.tribalchief.offlinearena.games.pool.PoolScreen
import com.tribalchief.offlinearena.games.pool.PoolShot
import com.tribalchief.offlinearena.games.pool.PoolState
import com.tribalchief.offlinearena.games.tictactoe.PlaceMark
import com.tribalchief.offlinearena.games.tictactoe.TicTacToeScreen
import com.tribalchief.offlinearena.games.tictactoe.TicTacToeState
import com.tribalchief.offlinearena.settings.HistoryScreen
import com.tribalchief.offlinearena.settings.SettingsScreen

@Composable
fun ArenaRoot(c: ArenaController) {
    AnimatedContent(
        c.current,
        transitionSpec = { (fadeIn(tween(320, 60)) + scaleIn(tween(380), 0.94f)) togetherWith (fadeOut(tween(180)) + scaleOut(tween(260), 1.04f)) },
        contentKey = { if (it is Screen.Match) "match" else it },
    ) { s ->
        when (s) {
            Screen.Home -> HomeScreen(c)
            is Screen.Setup -> SetupScreen(c, s.game)
            is Screen.Pick -> PickScreen(c, s.online)
            is Screen.Lobby -> LobbyScreen(c, s.game)
            Screen.Match -> c.match?.let { key(it) { MatchHost(c, it) } }
            Screen.Settings -> SettingsScreen({ c.back() })
            Screen.History -> HistoryScreen({ c.back() })
            is Screen.Rules -> RulesScreen(s.game) { c.back() }
        }
    }
}

@Suppress("UNCHECKED_CAST")
@Composable
private fun MatchHost(c: ArenaController, m: ActiveMatch) {
    val view by m.session.view.collectAsState()
    var rules by remember { mutableStateOf(false) }
    val info = FrameInfo(m.type, view, m.online, m.isHost, m.session.localSeats, m.subtitle, { c.leaveMatch() }, c.askLeave, { c.askLeave = it }, { c.newGame() }, { rules = true }, { m.session.dismissNotice() }, { m.session.retryAi() })
    when (m.type) {
        GameType.CHESS -> ChessScreen(m.session as MatchSession<ChessState, ChessAction>, info)
        GameType.LUDO -> LudoScreen(m.session as MatchSession<LudoState, LudoAction>, info)
        GameType.CARROM -> CarromScreen(m.session as MatchSession<CarromState, CarromShot>, info)
        GameType.POOL -> PoolScreen(m.session as MatchSession<PoolState, PoolShot>, info)
        GameType.TICTACTOE -> TicTacToeScreen(m.session as MatchSession<TicTacToeState, PlaceMark>, info, m.seatOfX, m.score)
    }
    if (rules) ArenaDialog("${m.type.title} rules", "", "Got it", { rules = false }, { rules = false }, cancel = "") {
        Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            RulesText.of(m.type).forEach { (h, t) -> Column { Text(h, style = MaterialTheme.typography.titleSmall, color = m.type.tone.accent); Text(t, style = MaterialTheme.typography.bodyMedium, color = Arena.Text) } }
        }
    }
}
