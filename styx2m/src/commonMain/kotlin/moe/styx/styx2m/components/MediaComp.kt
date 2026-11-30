package moe.styx.styx2m.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.russhwolf.settings.get
import moe.styx.common.compose.components.anime.MediaGenreListing
import moe.styx.common.compose.components.anime.MediaRelations
import moe.styx.common.compose.components.anime.StupidImageNameArea
import moe.styx.common.compose.components.misc.ExpandableText
import moe.styx.common.compose.extensions.localizedSynopsis
import moe.styx.common.compose.navigation.Navigator
import moe.styx.common.compose.settings
import moe.styx.common.compose.utils.LayoutSizes
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.data.Media
import moe.styx.styx2m.misc.pushMediaView


@Composable
fun MetadataArea(
    mediaStorage: MediaStorage,
    nav: Navigator,
    nameImageModifier: Modifier = Modifier,
    layoutSizes: LayoutSizes
) = Column {
    StupidImageNameArea(mediaStorage, nameImageModifier, requiredMaxHeight = 535.dp)
    AboutAndRelations(mediaStorage, nav, layoutSizes)
}

@Composable
fun AboutAndRelations(
    mediaStorage: MediaStorage,
    nav: Navigator,
    layoutSizes: LayoutSizes,
    onRelationClick: (Media) -> Unit = { nav.pushMediaView(it, true) }
) {
    AboutView(mediaStorage.media, layoutSizes)

    if (mediaStorage.hasSequel() || mediaStorage.hasPrequel()) {
        HorizontalDivider(Modifier.fillMaxWidth().padding(10.dp, 4.dp, 10.dp, 5.dp), thickness = 2.dp)
        MediaRelations(mediaStorage, onClick = onRelationClick)
    }
}

@Composable
fun AboutView(media: Media, layoutSizes: LayoutSizes) {
    val preferGerman = remember { settings["prefer-german-metadata", false] }
    val cleanSynopsis = remember(media, preferGerman) { media.localizedSynopsis(preferGerman) }
    Text("About", Modifier.padding(6.dp, 2.dp), style = MaterialTheme.typography.titleLarge)
    MediaGenreListing(media)
    if (!cleanSynopsis.isNullOrBlank()) {
        SelectionContainer {
            if (!layoutSizes.isLandScape && !layoutSizes.isMedium)
                ExpandableText(cleanSynopsis, Modifier.padding(6.dp), 4, MaterialTheme.typography.bodyMedium, false)
            else
                Text(cleanSynopsis, Modifier.padding(6.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
