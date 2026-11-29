package app.komorebi.ui.plugins

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.komorebi.KomorebiApplication
import app.komorebi.core.data.db.PluginDao
import app.komorebi.core.plugin.PluginInstallException
import app.komorebi.core.plugin.PluginInstaller
import app.komorebi.core.repo.OfficialRepo
import app.komorebi.core.repo.PluginRepoClient
import app.komorebi.core.repo.RepoEntry
import app.komorebi.core.repo.RepoException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One index row joined with the locally installed version (null = absent). */
data class RepoRow(val entry: RepoEntry, val installedVersion: Int?) {
    val installed: Boolean get() = installedVersion != null
    val updateAvailable: Boolean get() = installedVersion != null &&
        entry.isNewerThan(installedVersion)
}

data class RepoUiState(
    val loading: Boolean = false,
    val rows: List<RepoRow> = emptyList(),
    val official: Boolean = true,
    val repoUrl: String = OfficialRepo.INDEX_URL,
    val error: String? = null,
    val installingId: String? = null,
    val message: String? = null,
)

/**
 * Repo browser (spec §7.4/§9.7, issue #15): loads the signed index of the
 * active repo (prefs `repoUrl`, official by default), joins it with the
 * installed plugins and installs/updates entries through the full
 * verification chain (index signature → ZIP sha256 → size cap → installer).
 */
class RepoBrowserViewModel(
    private val client: PluginRepoClient,
    private val installer: PluginInstaller,
    private val pluginDao: PluginDao,
    private val repoUrl: Flow<String?>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _state = MutableStateFlow(RepoUiState())
    val state: StateFlow<RepoUiState> = _state.asStateFlow()

    val search = MutableStateFlow("")

    /** Case-insensitive filter over name/id/type (§9.7 "searchable list"). */
    val filtered: StateFlow<List<RepoRow>> = combine(state, search) { s, query ->
        val q = query.trim()
        if (q.isEmpty()) {
            s.rows
        } else {
            s.rows.filter {
                it.entry.name.contains(q, ignoreCase = true) ||
                    it.entry.id.contains(q, ignoreCase = true) ||
                    it.entry.type.contains(q, ignoreCase = true)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(
                loading = true,
                error = null,
                message = null,
            )
            try {
                val baseUrl = repoUrl.first()?.takeIf { it.isNotBlank() } ?: OfficialRepo.INDEX_URL
                val index = client.fetchIndex(baseUrl)
                val versions = pluginDao.observeAll().first().associate { it.id to it.version }
                _state.value = RepoUiState(
                    loading = false,
                    rows = index.entries.map { RepoRow(it, versions[it.id]) },
                    official = index.official,
                    repoUrl = index.baseUrl,
                )
            } catch (e: RepoException) {
                _state.value = _state.value.copy(loading = false, error = e.message)
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = e.message ?: "error")
            }
        }
    }

    /** §7.3 from the repo: download KBs → verify → extract → register. */
    fun install(row: RepoRow) {
        viewModelScope.launch {
            _state.value = _state.value.copy(installingId = row.entry.id, message = null)
            try {
                val baseUrl = _state.value.repoUrl
                val bytes = withContext(io) { client.downloadEntryZip(row.entry) }
                val plugin = withContext(io) { installer.installFromZip(bytes, baseUrl) }
                val versions = pluginDao.observeAll().first().associate { it.id to it.version }
                _state.value = _state.value.copy(
                    installingId = null,
                    rows = _state.value.rows.map {
                        if (it.entry.id == plugin.id) {
                            RepoRow(it.entry, versions[plugin.id])
                        } else {
                            it
                        }
                    },
                    message = if (row.installed) {
                        "Actualizado a v${plugin.version}: ${plugin.name}"
                    } else {
                        "Instalado v${plugin.version}: ${plugin.name}"
                    },
                )
            } catch (e: RepoException) {
                fail(e.message ?: "descarga rechazada")
            } catch (e: PluginInstallException) {
                fail(e.message ?: "instalación rechazada")
            } catch (e: Exception) {
                fail(e.message ?: "error inesperado")
            }
        }
    }

    private fun fail(message: String) {
        _state.value = _state.value.copy(installingId = null, message = message)
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    ?: error("KomorebiApplication missing from CreationExtras")
                val komorebi = app as KomorebiApplication
                RepoBrowserViewModel(
                    client = PluginRepoClient(),
                    installer = PluginInstaller(app.applicationContext, komorebi.database),
                    pluginDao = komorebi.database.pluginDao(),
                    repoUrl = komorebi.prefs.repoUrl,
                )
            }
        }
    }
}
