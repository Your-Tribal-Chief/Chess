package com.tribalchief.offlinearena.domain

/** Short rules shown in the app. They describe exactly what the rule engines enforce. */
object RulesText {
    fun of(game: GameType): List<Pair<String, String>> = when (game) {
        GameType.CHESS -> listOf(
            "Goal" to "Checkmate the opposing king: attack it so that no legal move saves it.",
            "Moving" to "Tap a piece to see its legal moves, then tap a square. You can also drag the piece. White moves first.",
            "Special moves" to "Castling on both sides, en passant and promotion to a queen, rook, bishop or knight are all supported.",
            "Draws" to "Stalemate, insufficient material, the fifty-move rule and threefold repetition end the game in a draw. In Bluetooth games you can also offer one.",
            "Computer" to "Easy and Medium limit the strength of the Stockfish engine. Hard lets it play at full strength.",
        )
        GameType.LUDO -> listOf(
            "Goal" to "Be the first to bring all four tokens around the board and into the home triangle.",
            "Entering" to "Only a six brings a token out of the yard, onto your coloured start square.",
            "Extra rolls" to "You roll again after a six, after a capture and after bringing a token home. A third six in a row is lost and the turn passes.",
            "Capturing" to "Landing on a single opponent token sends it back to its yard. Star squares and start squares are safe.",
            "Blocks" to "Two tokens of one colour on the same open square form a block. Opponents may pass it but not land on it.",
            "Home" to "The last step needs the exact number.",
        )
        GameType.CARROM -> listOf(
            "Goal" to "Pocket your nine coins before the other side does. The first player has White and breaks.",
            "Striking" to "Slide the striker along your baseline, pull back on the board to aim, and let go. A longer pull is a harder stroke.",
            "Turns" to "Pocketing one of your own coins gives another stroke. An opponent's coin stays down and your turn ends.",
            "Queen" to "You may pocket the red queen after your first own coin, and must cover her with another own coin in the same or the next stroke. Otherwise she returns to the middle.",
            "Fouls" to "If the striker falls, your coins from that stroke and one penalty coin come back. Your last coin may not fall before the queen is covered.",
            "Scoring" to "The winner gets one point for each opponent coin left, plus three for the queen. With four players, partners sit opposite each other.",
        )
        GameType.POOL -> listOf(
            "Goal" to "Pot all balls of your group, solids 1–7 or stripes 9–15, and then the 8 ball.",
            "Shooting" to "Drag on the table to turn the cue. Pull the power bar to the right and let go. Drag the red dot on the white ball to add spin.",
            "Groups" to "The table is open after the break. The first ball potted legally decides who plays which group.",
            "Fouls" to "Potting the cue ball, hitting nothing or a wrong ball first, or no ball reaching a cushion after contact. The opponent may then place the cue ball anywhere.",
            "8 ball" to "It wins only when your group was already cleared and the shot is clean. Potting it earlier, or with a foul, loses the game. On the break it is put back.",
        )
        GameType.TICTACTOE -> listOf(
            "Goal" to "Place three of your marks in a row, column or diagonal.",
            "Turns" to "Players take turns. The starting player changes every round.",
            "Computer" to "Hard looks at every possible continuation, so a draw is the best you can get.",
        )
    }
}
