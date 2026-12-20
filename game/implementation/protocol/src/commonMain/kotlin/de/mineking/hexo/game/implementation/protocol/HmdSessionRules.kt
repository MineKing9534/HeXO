package de.mineking.hexo.game.implementation.protocol

import de.mineking.hexo.board.GamePosition

// Shared condition for server & client
fun GamePosition<*>.canAbortHmdSession(): Boolean = turns.size <= 3
