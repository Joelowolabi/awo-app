package app.awo.ui.access

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.awo.R
import app.awo.data.Prefs
import app.awo.ui.components.AwoButton
import app.awo.ui.components.Btn
import app.awo.ui.components.FolderKind
import app.awo.ui.components.GlassFolder
import app.awo.ui.theme.AWO_NAME
import app.awo.ui.theme.Awo
import app.awo.ui.theme.AwoLayout
import app.awo.ui.theme.AwoRadius
import app.awo.ui.theme.AwoSpace
import app.awo.ui.theme.AwoType

/** What the app may read. */
enum class Access { NotAsked, Denied, DeniedForGood, Partial, Full }

private val READ = Manifest.permission.READ_MEDIA_IMAGES
private val PICKED = Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
private val LOCATION = Manifest.permission.ACCESS_MEDIA_LOCATION

fun granted(context: Context, p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

/** Reads the current state. Called on start and every time the app comes back (access can be revoked in Settings). */
fun currentAccess(activity: Activity): Access {
    val prefs = Prefs(activity)
    return when {
        granted(activity, READ) -> Access.Full
        granted(activity, PICKED) -> Access.Partial
        !prefs.askedForPhotos -> Access.NotAsked
        activity.shouldShowRequestPermissionRationale(READ) -> Access.Denied
        else -> Access.DeniedForGood
    }
}

/** Launcher for the system photo-access dialog. On Android 14 it offers all photos, chosen photos, or none. */
@Composable
fun rememberAccessRequest(onResult: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Prefs(context).askedForPhotos = true
        onResult()
    }
    return { launcher.launch(arrayOf(READ, PICKED, LOCATION)) }
}

fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/**
 * First run and the denied states. The design system's "First run" screen: one promise, one action,
 * one way to say "only some". When access was refused, the locked folder takes the collage's place.
 */
@Composable
fun AccessScreen(access: Access, onRequest: () -> Unit) {
    val context = LocalContext.current
    val c = Awo.c
    val denied = access == Access.Denied || access == Access.DeniedForGood
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Positions are fractions of the 915 dp design screen, so the layout holds on shorter ones.
        val k = maxHeight / 915.dp
        if (denied) {
            Box(Modifier.fillMaxWidth().padding(top = 118.dp * k), contentAlignment = Alignment.TopCenter) { GlassFolder(FolderKind.Lock) }
        } else Collage(Modifier.padding(top = 120.dp * k))
        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp).padding(top = 438.dp * k), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!denied) Icon(painterResource(R.drawable.awo_wordmark), AWO_NAME, Modifier.size(128.dp, 69.dp), tint = c.text1)
            Text(
                if (denied) "$AWO_NAME needs your photos" else "Your photos, your colour",
                style = AwoType.titleL, color = c.text1, textAlign = TextAlign.Center, modifier = Modifier.padding(top = if (denied) 24.dp else 10.dp),
            )
            Text(
                when (access) {
                    Access.DeniedForGood -> "Photo access is turned off. Turn it on in Settings, under Permissions, then come back."
                    Access.Denied -> "Without access there's nothing to style. $AWO_NAME reads your photos on this phone only and never changes an original."
                    else -> "$AWO_NAME reads your photos on this phone only. It saves edits as new copies and never changes an original."
                },
                style = AwoType.body, color = c.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = AwoSpace.s5),
            )
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = AwoLayout.margin).navigationBarsPadding().padding(bottom = AwoSpace.s6), horizontalAlignment = Alignment.CenterHorizontally) {
            if (access == Access.DeniedForGood) AwoButton("Open Settings", { openAppSettings(context) }, Modifier.fillMaxWidth(), Btn.Primary)
            else {
                AwoButton("Allow access to photos", onRequest, Modifier.fillMaxWidth(), Btn.Primary)
                // The system dialog itself offers "Select photos"; this says so up front.
                AwoButton("Choose some photos instead", onRequest, Modifier.padding(top = AwoSpace.s4), Btn.Text, ink = c.text2)
            }
        }
    }
}

/** Nine photos, two of them already in colour. */
@Composable
private fun Collage(modifier: Modifier) {
    val shots = listOf(R.drawable.first_run_1, R.drawable.first_run_2, R.drawable.first_run_3, R.drawable.first_run_4, R.drawable.first_run_5, R.drawable.first_run_6, R.drawable.first_run_7, R.drawable.first_run_8, R.drawable.first_run_9)
    val ground = Awo.c.ground
    val grey = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f); timesAssign(ColorMatrix().apply { setToScale(.6f, .6f, .6f, 1f) }) }) }
    val faded = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.75f) }) }
    Box(modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.padding(top = 10.dp).requiredSize(204.dp, 264.dp).graphicsLayer { rotationZ = -8f; alpha = .9f; compositingStrategy = CompositingStrategy.Offscreen }.padding(2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0..2) {
                    val n = r * 3 + i
                    Image(painterResource(shots[n]), null, contentScale = ContentScale.Crop, colorFilter = when (n) { 4 -> null; 1, 8 -> faded; else -> grey },
                        modifier = Modifier.weight(1f).height(80.dp).clip(RoundedCornerShape(AwoRadius.s)))
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.5f to ground.copy(alpha = 0f), .96f to ground)))
    }
}
