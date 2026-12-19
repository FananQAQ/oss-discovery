package com.lion.ossdiscovery.ui.favorites

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lion.ossdiscovery.R
import com.lion.ossdiscovery.ui.components.PlaceholderScreen

@Composable
fun FavoritesScreen(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = stringResource(R.string.favorites_title),
        message = stringResource(R.string.favorites_placeholder),
        icon = Icons.Filled.Favorite,
        modifier = modifier,
    )
}
