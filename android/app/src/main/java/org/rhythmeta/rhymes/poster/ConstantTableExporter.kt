package org.rhythmeta.rhymes.poster

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString

internal suspend fun exportConstants(
    context: Context, profile: Profile, catalog: InstalledCatalog, sections: List<ConstantSection>,
    filter: CatalogFilters, special: Boolean, scores: Boolean, dark: Boolean, save: Boolean,
) {
    val image = withContext(Dispatchers.Default) {
        val mai = profile.game == Game.MAIMAI
        val bitmap = if (mai) {
            MaiConstantPoster.render(context, profile, catalog, sections, filter, scores, dark)
        } else {
            ChuniConstantPoster.render(context, profile, catalog, sections, filter, scores, dark, special)
        }
        encodePoster(context, bitmap, "rhymes-constants-", quality = if (mai) 80 else 92)
    }
    if (save) {
        try {
            WebpImageExport.saveToGallery(context, image, "rhymes-constants", "Empty constant table")
        } finally {
            image.delete()
        }
    } else context.startActivity(WebpImageExport.chooserIntent(context, image, appString(R.string.text_chart_constants)))
}

internal fun InstalledCatalog.localCover(entry: ConstantEntry): String? =
    covers[entry.song.imageName]?.model?.value?.takeIf { it.startsWith('/') }
