package com.lion.ossdiscovery.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lion.ossdiscovery.R
import com.lion.ossdiscovery.ui.components.PlaceholderScreen

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = stringResource(R.string.settings_title),
        message = stringResource(R.string.settings_placeholder),
        icon = Icons.Filled.Settings,
        modifier = modifier,
    )
}
