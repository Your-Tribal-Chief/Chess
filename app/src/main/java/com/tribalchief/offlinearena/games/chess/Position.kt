package com.tribalchief.offlinearena.games.chess

import kotlin.math.abs

/** Squares are 0..63 with a1 = 0, h1 = 7, a8 = 56. */
fun squareName(sq: Int): String = "${'a' + (sq and 7)}${'1' + (sq shr 3)}"
fun squareOf(name: String): Int = (name[0] - 'a') + (name[1] - '1') * 8

data class ChessMove(val from: Int, val to: Int, val promotion: Char? = null) {
    val uci: String get() = squareName(from) + squareName(to) + (promotion?.toString() ?: "")

    companion object {
        fun parse(uci: String): ChessMove? {
            if (uci.length !in 4..5) return null
            if (uci[0] !in 'a'..'h' || uci[2] !in 'a'..'h' || uci[1] !in '1'..'8' || uci[3] !in '1'..'8') return null
            val promo = uci.getOrNull(4)
            if (promo != null && promo !in "qrbn") return null
            return ChessMove(squareOf(uci), squareOf(uci.substring(2)), promo)
        }
    }
}

/**
 * A chess position with complete legal move generation. Pieces are FEN letters ('P' white pawn,
 * 'p' black pawn), an empty square is '.'.
 */
class Position private constructor(
    val board: CharArray,
    val whiteToMove: Boolean,
    val castling: String,
    val enPassant: Int,
    val halfMoves: Int,
    val fullMoves: Int,
) {
    fun pieceAt(sq: Int): Char = board[sq]

    fun fen(): String = "${placement()} ${if (whiteToMove) "w" else "b"} ${castling.ifEmpty { "-" }} " +
        "${if (enPassant >= 0) squareName(enPassant) else "-"} $halfMoves $fullMoves"

    private fun placement() = buildString {
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0..7) {
                val p = board[rank * 8 + file]
                if (p == '.') empty++ else {
                    if (empty > 0) { append(empty); empty = 0 }
                    append(p)
                }
            }
            if (empty > 0) append(empty)
            if (rank > 0) append('/')
        }
    }

    /**
     * Identity for the repetition rule. The en passant square counts only when a capture there is
     * really possible.
     */
    fun repetitionKey(): String {
        val ep = if (enPassant >= 0 && legalMoves().any { it.to == enPassant && board[it.from].lowercaseChar() == 'p' }) squareName(enPassant) else "-"
        return "${placement()} ${if (whiteToMove) "w" else "b"} ${castling.ifEmpty { "-" }} $ep"
    }

    fun kingSquare(white: Boolean): Int = board.indexOf(if (white) 'K' else 'k')

    fun inCheck(white: Boolean = whiteToMove): Boolean = kingSquare(white).let { it >= 0 && isAttacked(it, !white) }

    fun isAttacked(sq: Int, byWhite: Boolean): Boolean {
        val f = sq and 7; val r = sq shr 3
        fun at(df: Int, dr: Int): Char {
            val nf = f + df; val nr = r + dr
            return if (nf in 0..7 && nr in 0..7) board[nr * 8 + nf] else '.'
        }
        val pawn = if (byWhite) 'P' else 'p'
        val dr = if (byWhite) -1 else 1
        if (at(-1, dr) == pawn || at(1, dr) == pawn) return true
        val knight = if (byWhite) 'N' else 'n'
        for (d in KNIGHT) if (at(d[0], d[1]) == knight) return true
        val king = if (byWhite) 'K' else 'k'
        for (d in KING) if (at(d[0], d[1]) == king) return true
        for ((i, d) in KING.withIndex()) {
            val slider = if (i < 4) (if (byWhite) 'R' else 'r') else (if (byWhite) 'B' else 'b')
            val queen = if (byWhite) 'Q' else 'q'
            var nf = f + d[0]; var nr = r + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val p = board[nr * 8 + nf]
                if (p != '.') { if (p == slider || p == queen) return true; break }
                nf += d[0]; nr += d[1]
            }
        }
        return false
    }

    fun legalMoves(from: Int? = null): List<ChessMove> {
        val out = ArrayList<ChessMove>(40)
        for (sq in 0..63) {
            if (from != null && sq != from) continue
            val p = board[sq]
            if (p == '.' || p.isUpperCase() != whiteToMove) continue
            pseudoMoves(sq, p, out)
        }
        out.removeAll { m -> play(m).inCheck(whiteToMove) }
        return out
    }

    fun isLegal(move: ChessMove): Boolean = move in legalMoves(move.from)

    private fun pseudoMoves(sq: Int, p: Char, out: MutableList<ChessMove>) {
        val f = sq and 7; val r = sq shr 3
        fun enemy(t: Int) = board[t] != '.' && board[t].isUpperCase() != whiteToMove
        fun step(d: IntArray) {
            val nf = f + d[0]; val nr = r + d[1]
            if (nf in 0..7 && nr in 0..7) { val t = nr * 8 + nf; if (board[t] == '.' || enemy(t)) out.add(ChessMove(sq, t)) }
        }
        fun slide(range: IntRange) {
            for (i in range) {
                val d = KING[i]
                var nf = f + d[0]; var nr = r + d[1]
                while (nf in 0..7 && nr in 0..7) {
                    val t = nr * 8 + nf
                    if (board[t] == '.') out.add(ChessMove(sq, t)) else { if (enemy(t)) out.add(ChessMove(sq, t)); break }
                    nf += d[0]; nr += d[1]
                }
            }
        }
        when (p.lowercaseChar()) {
            'p' -> {
                val dir = if (whiteToMove) 1 else -1
                fun add(t: Int) {
                    if (t shr 3 == 0 || t shr 3 == 7) "qrbn".forEach { out.add(ChessMove(sq, t, it)) } else out.add(ChessMove(sq, t))
                }
                val one = sq + 8 * dir
                if (one in 0..63 && board[one] == '.') {
                    add(one)
                    val two = one + 8 * dir
                    if (r == (if (whiteToMove) 1 else 6) && board[two] == '.') out.add(ChessMove(sq, two))
                }
                for (df in intArrayOf(-1, 1)) {
                    val nf = f + df; val nr = r + dir
                    if (nf in 0..7 && nr in 0..7) { val t = nr * 8 + nf; if (enemy(t) || t == enPassant) add(t) }
                }
            }
            'n' -> KNIGHT.forEach(::step)
            'b' -> slide(4..7)
            'r' -> slide(0..3)
            'q' -> slide(0..7)
            'k' -> {
                KING.forEach(::step)
                val home = if (whiteToMove) 4 else 60
                if (sq == home && !isAttacked(home, !whiteToMove)) {
                    val rook = if (whiteToMove) 'R' else 'r'
                    if ((if (whiteToMove) 'K' else 'k') in castling && board[home + 3] == rook && board[home + 1] == '.' && board[home + 2] == '.' &&
                        !isAttacked(home + 1, !whiteToMove)) out.add(ChessMove(home, home + 2))
                    if ((if (whiteToMove) 'Q' else 'q') in castling && board[home - 4] == rook && board[home - 1] == '.' && board[home - 2] == '.' &&
                        board[home - 3] == '.' && !isAttacked(home - 1, !whiteToMove)) out.add(ChessMove(home, home - 2))
                }
            }
        }
    }

    /** Square of the piece captured by [m], or -1. Differs from the target only for en passant. */
    fun captureSquare(m: ChessMove): Int = when {
        board[m.to] != '.' -> m.to
        board[m.from].lowercaseChar() == 'p' && m.to == enPassant -> if (whiteToMove) m.to - 8 else m.to + 8
        else -> -1
    }

    fun isCastling(m: ChessMove): Boolean = board[m.from].lowercaseChar() == 'k' && abs(m.to - m.from) == 2 && (m.to shr 3) == (m.from shr 3)

    /** Plays a move without checking whether it is legal. */
    fun play(m: ChessMove): Position {
        val b = board.copyOf()
        val p = b[m.from]
        val captured = captureSquare(m)
        if (captured >= 0) b[captured] = '.'
        b[m.from] = '.'
        b[m.to] = m.promotion?.let { if (whiteToMove) it.uppercaseChar() else it } ?: p
        if (isCastling(m)) {
            if (m.to > m.from) { b[m.to - 1] = b[m.to + 1]; b[m.to + 1] = '.' } else { b[m.to + 1] = b[m.to - 2]; b[m.to - 2] = '.' }
        }
        val rights = castling.filterNot { c ->
            when (c) {
                'K' -> m.from == 4 || m.from == 7 || m.to == 7
                'Q' -> m.from == 4 || m.from == 0 || m.to == 0
                'k' -> m.from == 60 || m.from == 63 || m.to == 63
                else -> m.from == 60 || m.from == 56 || m.to == 56
            }
        }
        val pawn = p.lowercaseChar() == 'p'
        val ep = if (pawn && abs(m.to - m.from) == 16) (m.from + m.to) / 2 else -1
        return Position(b, !whiteToMove, rights, ep, if (pawn || captured >= 0) 0 else halfMoves + 1, fullMoves + if (whiteToMove) 0 else 1)
    }

    fun insufficientMaterial(): Boolean {
        val pieces = board.withIndex().filter { it.value != '.' && it.value.lowercaseChar() != 'k' }
        if (pieces.isEmpty()) return true
        if (pieces.size == 1) return pieces[0].value.lowercaseChar() in "bn"
        // Any number of bishops that all stand on one square colour cannot mate.
        return pieces.all { it.value.lowercaseChar() == 'b' } &&
            pieces.map { ((it.index and 7) + (it.index shr 3)) and 1 }.distinct().size == 1
    }

    /** Standard algebraic notation of a legal move. */
    fun san(m: ChessMove): String {
        val p = board[m.from]
        val after = play(m)
        val suffix = if (after.inCheck()) (if (after.legalMoves().isEmpty()) "#" else "+") else ""
        if (isCastling(m)) return (if (m.to > m.from) "O-O" else "O-O-O") + suffix
        val capture = captureSquare(m) >= 0
        val target = squareName(m.to)
        if (p.lowercaseChar() == 'p') {
            return (if (capture) "${'a' + (m.from and 7)}x" else "") + target + (m.promotion?.let { "=" + it.uppercaseChar() } ?: "") + suffix
        }
        val rivals = legalMoves().filter { it.to == m.to && it.from != m.from && board[it.from] == p }
        val dis = when {
            rivals.isEmpty() -> ""
            rivals.none { (it.from and 7) == (m.from and 7) } -> squareName(m.from).take(1)
            rivals.none { (it.from shr 3) == (m.from shr 3) } -> squareName(m.from).drop(1)
            else -> squareName(m.from)
        }
        return p.uppercaseChar() + dis + (if (capture) "x" else "") + target + suffix
    }

    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        private val KNIGHT = arrayOf(intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, -1), intArrayOf(1, -2), intArrayOf(-1, -2), intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, 2))

        /** First four directions are straight, last four diagonal. */
        private val KING = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1), intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1))

        fun start(): Position = fromFen(START_FEN)

        fun fromFen(fen: String): Position {
            val parts = fen.trim().split(' ')
            require(parts.size >= 4) { "Bad FEN: $fen" }
            val b = CharArray(64) { '.' }
            val ranks = parts[0].split('/')
            require(ranks.size == 8) { "Bad FEN: $fen" }
            ranks.forEachIndexed { i, row ->
                var file = 0
                for (c in row) if (c.isDigit()) file += c - '0' else { require(file < 8 && c in "PNBRQKpnbrqk"); b[(7 - i) * 8 + file] = c; file++ }
                require(file == 8) { "Bad FEN: $fen" }
            }
            return Position(
                b, parts[1] == "w", parts[2].filter { it in "KQkq" },
                if (parts[3] == "-") -1 else squareOf(parts[3]),
                parts.getOrNull(4)?.toIntOrNull() ?: 0, parts.getOrNull(5)?.toIntOrNull() ?: 1,
            )
        }
    }
}
