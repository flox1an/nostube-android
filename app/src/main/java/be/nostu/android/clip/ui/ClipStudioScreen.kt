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
 * Full-bleed Clip Studio host for the NosTube upload tab: Camera -> Editor -> Publish
 * (the film renders in the background while the post is filled in).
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
    onPublished: (be.nostu.android.core.nostr.VideoItem) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    vm: ClipStudioViewModel = viewModel(),
) {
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

    // Publish handles its own back (it may be uploading); everything else steps back through the studio.
    BackHandler(enabled = vm.screen != StudioScreen.Publish) {
        when {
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

            StudioScreen.Publish -> PublishScreen(
                vm = vm,
                account = account,
                blossomServers = blossomServers,
                blossomClient = blossomClient,
                signerManager = signerManager,
                videoRepository = videoRepository,
                onOpenSettings = onOpenSettings,
                onDone = { video ->
                    // Published: the project is done. Clear it so the next visit starts at the camera.
                    vm.newVideo()
                    onPublished(video)
                },
            )
        }

        if (vm.screen == StudioScreen.Camera) {
            ClipToastHost(vm)
        }
        ClipConfirmHost(vm)
    }
}
