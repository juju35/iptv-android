package me.jstephan.iptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import me.jstephan.iptv.model.Catalog
import me.jstephan.iptv.model.Category
import me.jstephan.iptv.model.MediaItem
import me.jstephan.iptv.model.MediaKind

/** A list of the catalog with how many items it holds. */
data class CategoryEntry(val category: Category, val count: Int)

/** One kind's lists, grouped once per catalog: screens never re-scan 100,000 items while they draw. */
class KindIndex(
    val kind: MediaKind,
    val items: List<MediaItem>,
    /** The provider's lists that hold something, in its order. */
    val categories: List<CategoryEntry>,
    private val byCategory: Map<String, List<MediaItem>>,
    val search: SearchIndex,
    /** Best rated first; the provider's first ten when it rates too few. */
    val top: List<MediaItem>,
) {
    fun items(categoryId: String?): List<MediaItem> = if (categoryId == null) items else byCategory[categoryId].orEmpty()
}

class CatalogIndex private constructor(private val kinds: Map<MediaKind, KindIndex>) {
    operator fun get(kind: MediaKind): KindIndex = kinds.getValue(kind)

    val isEmpty: Boolean get() = kinds.values.all { it.items.isEmpty() }

    companion object {
        private const val TOP_SIZE = 10

        suspend fun build(catalog: Catalog): CatalogIndex = withContext(Dispatchers.Default) {
            coroutineScope {
                val built = MediaKind.entries.map { kind -> async { kind(catalog, kind) } }.awaitAll()
                CatalogIndex(built.associateBy { it.kind })
            }
        }

        private suspend fun kind(catalog: Catalog, kind: MediaKind): KindIndex {
            val items = catalog.items(kind)
            val byCategory = HashMap<String, MutableList<MediaItem>>()
            for (item in items) {
                for (id in item.categoryIds) byCategory.getOrPut(id) { ArrayList() } += item
            }
            val categories = catalog.categories(kind).mapNotNull { category ->
                byCategory[category.id]?.size?.let { CategoryEntry(category, it) }
            }
            val rated = items.filter { (it.rating ?: 0.0) > 0 }
            val top = if (rated.size >= TOP_SIZE) rated.sortedByDescending { it.rating }.take(TOP_SIZE) else items.take(TOP_SIZE)
            val shownTop = if (kind == MediaKind.LIVE) emptyList() else top
            return KindIndex(kind, items, categories, byCategory, SearchIndex.build(items), shownTop)
        }
    }
}
