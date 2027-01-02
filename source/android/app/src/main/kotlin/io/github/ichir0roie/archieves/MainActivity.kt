package io.github.ichir0roie.archieves

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.ichir0roie.archieves.ui.App
import io.github.ichir0roie.archieves.ui.AppActions
import io.github.ichir0roie.archieves.ui.AppViewModel
import io.github.ichir0roie.archieves.ui.ArchievesTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels {
        viewModelFactory {
            initializer {
                val application = application as ArchievesApplication
                AppViewModel(application.auth, application.api)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions =
            AppActions(
                signIn = { email, password -> viewModel.signIn(email, password) },
                confirmCode = { viewModel.confirmCode(it) },
                signOut = viewModel::signOut,
                loadLog = viewModel::loadLog,
                openGame = viewModel::openGame,
                closeGame = viewModel::closeGame,
            )
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            ArchievesTheme { App(state, actions) }
        }
    }
}
