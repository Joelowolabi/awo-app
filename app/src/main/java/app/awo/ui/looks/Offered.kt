package app.awo.ui.looks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.awo.data.Looks
import app.awo.data.Styles
import app.awo.edit.Look

/** Everything that can go on a photo: My style, once it has learned enough, then the user's looks. Null while loading. */
@Composable
fun offeredLooks(): List<Look>? {
    val context = LocalContext.current; val styles = Styles(context)
    val looks = Looks(context).list.collectAsState().value; val n = styles.examples.collectAsState().value.size
    return remember(looks, n) { looks?.let { listOfNotNull(styles.look) + it } }
}
