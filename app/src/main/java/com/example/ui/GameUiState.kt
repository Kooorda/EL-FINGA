package com.example.ui

sealed interface GameError {
  data object Offline : GameError
  data object SslError : GameError
  data class HttpError(val statusCode: Int) : GameError
  data object RendererGone : GameError
  data object Generic : GameError
}

data class GameUiState(
  val isLoading: Boolean = true,
  val isCheckingSession: Boolean = false,
  val progress: Int = 0,
  val error: GameError? = null,
)
