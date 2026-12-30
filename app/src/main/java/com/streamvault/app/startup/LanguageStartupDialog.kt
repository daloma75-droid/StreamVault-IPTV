package com.streamvault.app.startup

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.streamvault.core.ui.interaction.TvPrimaryButton
import com.streamvault.core.ui.interaction.TvSecondaryButton
import com.streamvault.domain.model.ContentType
import com.streamvault.feature.catalog.presentation.components.TmdbPosters

/** Asks on every start which language to show in live TV, movies and series. */
@Composable
fun LanguageStartupDialog(viewModel: LanguageStartupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.dismissed || state.sections.all { it.options.isEmpty() }) return

    val context = LocalContext.current
    var tmdbKey by remember { mutableStateOf(TmdbPosters.apiKey(context)) }
    val continueFocus = remember { FocusRequester() }
    val confirm = {
        TmdbPosters.setApiKey(context, tmdbKey)
        viewModel.confirm()
    }

    Dialog(onDismissRequest = confirm) {
        Surface(shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier.padding(24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Elige el idioma", style = MaterialTheme.typography.titleLarge)
                state.sections.filter { it.options.isNotEmpty() }.forEach { section ->
                    Text(
                        when (section.type) {
                            ContentType.LIVE -> "TV en vivo"
                            ContentType.MOVIE -> "Películas"
                            else -> "Series"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (listOf(null) + section.options).forEach { language ->
                            TvSecondaryButton(onClick = { viewModel.select(section.type, language) }) {
                                val mark = if (language == section.selected) "✓ " else ""
                                Text(mark + (language?.label ?: "Todos"))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = tmdbKey,
                    onValueChange = { tmdbKey = it },
                    label = { Text("Clave API de TMDB (portadas)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "This product uses the TMDB API but is not endorsed or certified by TMDB. Based on StreamVault.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TvPrimaryButton(onClick = confirm, modifier = Modifier.focusRequester(continueFocus)) {
                    Text("Continuar")
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { continueFocus.requestFocus() } }
}
