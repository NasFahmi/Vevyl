package com.example.vevyl.presentation.navigation

import kotlinx.serialization.Serializable

sealed interface Screen {
    @Serializable
    data object Home : Screen

    @Serializable
    data object Transactions : Screen

    @Serializable
    data object Budget : Screen

    @Serializable
    data object AIAssistant : Screen

    @Serializable
    data object Settings : Screen
}
