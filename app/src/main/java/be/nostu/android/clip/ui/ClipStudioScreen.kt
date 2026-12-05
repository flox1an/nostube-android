package be.nostu.android.clip.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import be.nostu.android.clip.AudioSettings
import be.nostu.android.clip.ClipStudioViewModel
import be.nostu.android.clip.EditorMode
import be.nostu.android.clip.StudioScreen
import be.nostu.android.core.nostr.AccountState
import be.nostu.android.core.nostr.BlossomClient
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.data.repository.VideoRepository

/**
 * Full-bleed Clip Studio host: Camera -> Editor -> Result + Nostr PublishSheet.
 * Mirrors the 1:1 Clip web app lifecycle natively inside NosTube Android.
 */
@UnstableApi
@Composable
fun ClipStudioScreen(
    account: AccountState,
    blossomServers: List<BlossomServerConfig>,
    blossomClient: BlossomClient,
    signerManager: SignerManager,
    videoRepository: VideoRepository,
    onOpenSettings: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    vm: ClipStudioViewModel = viewModel(),
) {
    var publishOpen by remember { mutableStateOf(false) }
    var pendingMusicCallback by remember { mutableStateOf<Pair<AudioSettings, (AudioSettings?) -> Unit>?>(null) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) vm.importFiles(uris)
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val pending = pendingMusicCallback
        pendingMusicCallback = null
        if (uri != null && pending != null) {
            vm.pickMusic(uri, pending.first, pending.second)
        } else {
            pending?.second?.invoke(null)
        }
    }

    val pickVideos: () -> Unit = { videoPicker.launch(arrayOf("video/*")) }
    val pickMusic: (AudioSettings, (AudioSettings?) -> Unit) -> Unit = { defaults, done ->
        pendingMusicCallback = defaults to done
        audioPicker.launch(arrayOf("audio/*"))
    }

    BackHandler(enabled = !publishOpen) {
        when {
            vm.exporting != null -> vm.cancelExport()
            vm.screen == StudioScreen.Result -> vm.backToEditor()
            vm.screen == StudioScreen.Editor && vm.editorMode == EditorMode.Annotate -> vm.switchEditorMode(EditorMode.Cut)
            vm.screen == StudioScreen.Editor -> vm.goCamera()
            else -> onExit()
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        when (vm.screen) {
            StudioScreen.Camera -> CameraScreen(
                vm = vm,
                pickVideos = pickVideos,
                pickMusic = pickMusic,
                onExit = onExit,
            )

            StudioScreen.Editor -> EditorScreen(
                vm = vm,
                pickVideos = pickVideos,
                pickMusic = pickMusic,
            )

            StudioScreen.Result -> ResultScreen(
                vm = vm,
                onPublish = { publishOpen = true },
            )
        }

        if (vm.screen == StudioScreen.Camera) {
            ClipToastHost(vm)
        }
        ClipConfirmHost(vm)

        if (publishOpen && vm.result != null) {
            PublishSheet(
                vm = vm,
                account = account,
                blossomServers = blossomServers,
                blossomClient = blossomClient,
                signerManager = signerManager,
                videoRepository = videoRepository,
                onOpenSettings = {
                    publishOpen = false
                    onOpenSettings()
                },
                onDismiss = { publishOpen = false },
            )
        }
    }
}
