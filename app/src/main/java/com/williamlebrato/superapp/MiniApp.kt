package com.williamlebrato.superapp

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

data class MiniApp(
    val id: String,
    val name: String,
    val description: String,
    val accentColor: Color,
    val icon: ImageVector,
    val content: @Composable (onBack: () -> Unit) -> Unit
)

/**
 * Central registry for all native mini-apps inside SuperApp.
 * Starts empty — add new native mini-apps (e.g., Bull Run) here!
 */
object MiniAppRegistry {
    val apps: List<MiniApp> = emptyList()
}
