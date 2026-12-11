package com.handover.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.handover.app.R
import com.handover.core.designsystem.component.EmptyState

/** The Home tab. The dashboard arrives with M5; scanning is the fastest way in (proposal §5.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeTab(onScan: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_home), style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(onClick = onScan) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.home_scan))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onScan,
                icon = { Icon(Icons.Outlined.QrCodeScanner, contentDescription = null) },
                text = { Text(stringResource(R.string.home_scan)) },
            )
        },
    ) { padding ->
        EmptyState(
            Icons.Outlined.Home,
            stringResource(R.string.home_empty_title),
            stringResource(R.string.home_empty_message),
            modifier = Modifier.padding(padding),
        )
    }
}
