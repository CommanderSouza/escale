package de.mm20.launcher2.ui.scan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.mm20.launcher2.preferences.ui.ScanSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideCompositionLocals
import de.mm20.launcher2.ui.locals.LocalDarkTheme
import de.mm20.launcher2.ui.theme.LauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.scan.Code
import local.escale.scan.CodeReader
import local.escale.scan.Kind
import local.escale.scan.ScanHistory
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

internal sealed interface Page {
    data object Camera : Page
    data object Working : Page
    data object History : Page
    data class Found(val code: Code) : Page
    /** The codes of a picture, or none with [problem] saying why. */
    data class Pick(val codes: List<Code>, val problem: Int?) : Page
    data class Make(val text: String, val kind: Kind = Kind.Qr) : Page
}

internal class ScanVM(app: android.app.Application) : AndroidViewModel(app), KoinComponent {
    private val reader: CodeReader by inject()
    private val settings: ScanSettings by inject()
    val history: ScanHistory by inject()
    val pages = mutableStateListOf<Page>()

    private var shown: Code? = null
    private var shownAt = 0L

    /** False for the code that was just looked at, while it stays in front of the camera. */
    fun isNew(code: Code): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (code == shown && now - shownAt < 1500) {
            shownAt = now
            return false
        }
        return true
    }

    /** Called on the way back to the camera. */
    fun returning() {
        shownAt = SystemClock.elapsedRealtime()
    }

    fun found(code: Code) {
        shown = code
        pages += Page.Found(code)
        viewModelScope.launch { if (settings.history.first()) history.add(code) }
    }

    fun read(image: Uri) {
        pages += Page.Working
        viewModelScope.launch {
            val codes = withContext(Dispatchers.IO) { runCatching { reader.read(getApplication(), image) } }
            val at = pages.indexOf(Page.Working)
            if (at < 0) return@launch // left in the meantime
            pages.removeAt(at)
            val found = codes.getOrNull()
            when {
                found == null -> pages += Page.Pick(emptyList(), R.string.scan_bad_image)
                found.isEmpty() -> pages += Page.Pick(emptyList(), R.string.scan_no_code)
                found.size == 1 -> found(found.single())
                else -> pages += Page.Pick(found, null)
            }
        }
    }
}

/** Scans codes, reads them from pictures, makes them, and answers other apps that ask for a scan. */
class ScanActivity : BaseActivity() {
    private val reader: CodeReader by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isRequest = intent.action == ACTION_ZXING && callingActivity != null
        setContent {
            val vm: ScanVM = viewModel()
            if (vm.pages.isEmpty()) start(vm)
            val page = vm.pages.last()
            val back = {
                if (vm.pages.size > 1) {
                    vm.pages.removeAt(vm.pages.lastIndex)
                    vm.returning()
                } else finish()
            }
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) vm.read(it) }
            ProvideCompositionLocals {
                LauncherTheme {
                    val dark = LocalDarkTheme.current || page == Page.Camera
                    SideEffect {
                        WindowInsetsControllerCompat(window, window.decorView).run {
                            isAppearanceLightStatusBars = !dark
                            isAppearanceLightNavigationBars = !dark
                        }
                    }
                    BackHandler(enabled = vm.pages.size > 1) { back() }
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                        when (page) {
                            Page.Camera -> CameraPage(
                                reader = reader,
                                onCode = { code ->
                                    if (isRequest) answer(code)
                                    else if (vm.isNew(code)) vm.found(code)
                                },
                                onBack = back,
                                onImage = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                onHistory = { vm.pages += Page.History }.takeUnless { isRequest },
                                onMake = { vm.pages += Page.Make("") }.takeUnless { isRequest },
                            )
                            Page.Working -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            Page.History -> {
                                val entries by vm.history.entries.collectAsStateWithLifecycle()
                                HistoryPage(entries, back, { vm.pages += Page.Found(it.code) }, vm.history::remove, vm.history::clear)
                            }
                            is Page.Pick -> PickPage(page, back) { if (isRequest) answer(it) else vm.found(it) }
                            is Page.Found -> if (isRequest) answer(page.code) else ResultPage(
                                code = page.code,
                                onBack = back,
                                onShow = { vm.pages += Page.Make(page.code.text, kindOf(page.code)) },
                            )
                            is Page.Make -> MakePage(page, back)
                        }
                    }
                }
            }
        }
    }

    private fun start(vm: ScanVM) {
        val image = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        when {
            intent.action == ACTION_MAKE -> vm.pages += Page.Make(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
            intent.action == Intent.ACTION_SEND && image != null -> vm.read(image)
            intent.action == Intent.ACTION_SEND ->
                vm.pages += Page.Make(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
            else -> vm.pages += Page.Camera
        }
    }

    private fun answer(code: Code) {
        setResult(
            Activity.RESULT_OK,
            Intent().putExtra("SCAN_RESULT", code.text).putExtra("SCAN_RESULT_FORMAT", code.legacyFormat),
        )
        finish()
    }

    companion object {
        /** What the "Barcode Scanner" app answered to, still asked for by many apps. */
        private const val ACTION_ZXING = "com.google.zxing.client.android.SCAN"
        private const val ACTION_MAKE = "local.escale.action.MAKE_CODE"

        fun intent(context: Context): Intent = Intent(context, ScanActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
