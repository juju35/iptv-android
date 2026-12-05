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

/** A list of the catalog with how many items it holds; its name as shown (text to remove taken out). */
data class CategoryEntry(val category: Category, val count: Int)

/** A list as offered in Settings: whatever the filters, with its name as the provider sends it. */
data class ListOption(val key: String, val kind: MediaKind, val name: String, val originalName: String, val count: Int)

/** One kind's lists, grouped once per catalog and filters: screens never re-scan 100,000 items while they draw. */
class KindIndex(
    val kind: MediaKind,
    val items: List<MediaItem>,
    /** The provider's lists that hold something shown, in its order. */
    val categories: List<CategoryEntry>,
    private val byCategory: Map<String, List<MediaItem>>,
    val search: SearchIndex,
    /** Best rated first; the provider's first ten when it rates too few. */
    val top: List<MediaItem>,
    /** Every list, hidden ones included, for Settings. */
    val listOptions: List<ListOption>,
) {
    fun items(categoryId: String?): List<MediaItem> = if (categoryId == null) items else byCategory[categoryId].orEmpty()
}

/** The catalog as shown: filtered, lists renamed, grouped, with what Settings offers to filter. */
class CatalogIndex private constructor(
    private val kinds: Map<MediaKind, KindIndex>,
    val languages: List<ContentTags.Option>,
    val qualities: List<ContentTags.Option>,
    /** My list's items still in the catalog, most recently added first. */
    val myList: List<MediaItem>,
    /** Home's film and series rows chosen in Settings; null for the default rows. */
    val homeLists: List<Pair<MediaKind, CategoryEntry>>?,
) {
    operator fun get(kind: MediaKind): KindIndex = kinds.getValue(kind)

    val isEmpty: Boolean get() = kinds.values.all { it.items.isEmpty() }

    companion object {
        private const val TOP_SIZE = 10

        /** [previous]: the index of the same catalogue before a filter changed, whose search names are reused. */
        suspend fun build(
            catalog: Catalog,
            organize: Organize = Organize(),
            providerId: String = "",
            previous: CatalogIndex? = null,
        ): CatalogIndex =
            withContext(Dispatchers.Default) {
                val filter = Filter(catalog, organize, providerId)
                val built = coroutineScope {
                    MediaKind.entries.map { kind -> async { kind(catalog, kind, filter, previous?.get(kind)?.search) } }.awaitAll()
                }
                val kinds = built.associateBy { it.kind }
                val byId = built.flatMap { it.items }.associateBy { it.id }
                val homeKeys = organize.homeLists.toSet()
                val home = listOf(MediaKind.MOVIE, MediaKind.SERIES).flatMap { kind ->
                    kinds.getValue(kind).categories
                        .filter { Organize.listKey(providerId, kind, it.category.id) in homeKeys }
                        .map { kind to it }
                }
                CatalogIndex(
                    kinds = kinds,
                    languages = filter.languageOptions,
                    qualities = filter.qualityOptions,
                    myList = organize.myList.distinct().mapNotNull(byId::get),
                    homeLists = home.ifEmpty { null },
                )
            }

        private suspend fun kind(catalog: Catalog, kind: MediaKind, filter: Filter, previousSearch: SearchIndex?): KindIndex {
            // Once each, with every list it is in: panels list a stream again for each of its lists, and a list can't show
            // the same key twice. Keeping only the first entry let the copy from a visible list bring a hidden list's item
            // back into "All" and the search.
            val all = mergeDuplicates(catalog.items(kind))
            val items = all.filter(filter::isVisible)
            val byCategory = group(items)
            val rawCounts = group(all).mapValues { it.value.size }
            val categories = catalog.categories(kind).filter { filter.isVisible(kind, it) }.mapNotNull { category ->
                byCategory[category.id]?.size?.let { CategoryEntry(category.copy(name = filter.displayName(category.name)), it) }
            }
            val options = catalog.categories(kind).mapNotNull { category ->
                val count = rawCounts[category.id] ?: return@mapNotNull null
                ListOption(filter.key(kind, category.id), kind, filter.displayName(category.name), category.name, count)
            }
            val rated = items.filter { (it.rating ?: 0.0) > 0 }
            val top = when {
                kind == MediaKind.LIVE -> emptyList()
                rated.size >= TOP_SIZE -> rated.sortedByDescending { it.rating }.take(TOP_SIZE)
                else -> items.take(TOP_SIZE)
            }
            return KindIndex(kind, items, categories, byCategory, SearchIndex.build(items, previousSearch), top, options)
        }

        /**
         * Each id once, where the provider first lists it, with the lists of all its entries. One pass and one map, as the
         * `distinctBy` it replaces; an item is only copied when it is listed again in a list it isn't in yet.
         */
        internal fun mergeDuplicates(items: List<MediaItem>): List<MediaItem> {
            val position = HashMap<String, Int>(items.size * 2)
            val merged = ArrayList<MediaItem>(items.size)
            for (item in items) {
                val index = position.putIfAbsent(item.id, merged.size)
                if (index == null) {
                    merged += item
                    continue
                }
                val known = merged[index]
                val added = item.categoryIds.filter { it !in known.categoryIds }
                if (added.isNotEmpty()) merged[index] = known.copy(categoryIds = known.categoryIds + added)
            }
            return merged
        }

        private fun group(items: List<MediaItem>): Map<String, List<MediaItem>> {
            val groups = HashMap<String, MutableList<MediaItem>>()
            for (item in items) {
                for (id in item.categoryIds) groups.getOrPut(id) { ArrayList() } += item
            }
            return groups
        }
    }

    /** The iOS app's rules: an item is hidden as soon as one of its lists is (by hand, by language or as a test list). */
    private class Filter(catalog: Catalog, private val organize: Organize, private val providerId: String) {
        /** List id → the language in its name, per kind ("FR | Movies" → FR): Xtream numbers each kind's lists apart. */
        private val listLanguages = MediaKind.entries.associateWith { kind ->
            catalog.categories(kind).mapNotNull { category -> ContentTags.language(category.name)?.let { category.id to it } }.toMap()
        }
        private val testLiveLists = if (organize.hidesTestChannels) {
            catalog.categories(MediaKind.LIVE).filter { ContentTags.isTest(it.name) }.mapTo(HashSet()) { it.id }
        } else {
            emptySet()
        }

        val languageOptions = ContentTags.options(MediaKind.entries.flatMap { kind -> catalog.items(kind).mapNotNull(::language) })
        val qualityOptions = ContentTags.options(catalog.items(MediaKind.LIVE).mapNotNull { ContentTags.quality(it.name) })

        /** An item's own tag ("… (VOSTFR)") wins over its list's ("FR | Movies"). */
        fun language(item: MediaItem): String? =
            ContentTags.language(item.name) ?: item.categoryIds.firstNotNullOfOrNull { listLanguages[item.kind]?.get(it) }

        fun key(kind: MediaKind, categoryId: String) = Organize.listKey(providerId, kind, categoryId)

        /** Cleaned (the default, as on iptv for Apple: "★ Films ★" reads "Films"), or only once a text is to be taken out. */
        fun displayName(name: String) = if (organize.cleansListNames || organize.listNameRemovals.isNotEmpty()) {
            ContentTags.cleanedName(name, organize.listNameRemovals)
        } else {
            name
        }

        private fun isHiddenList(kind: MediaKind, categoryId: String): Boolean =
            key(kind, categoryId) in organize.hiddenLists ||
                listLanguages[kind]?.get(categoryId)?.let { it in organize.hiddenLanguages } == true ||
                (kind == MediaKind.LIVE && categoryId in testLiveLists)

        fun isVisible(kind: MediaKind, category: Category) = !isHiddenList(kind, category.id)

        fun isVisible(item: MediaItem): Boolean {
            if (item.categoryIds.any { isHiddenList(item.kind, it) }) return false
            if (organize.hidesTestChannels && item.kind == MediaKind.LIVE && ContentTags.isTest(item.name)) return false
            if (organize.hiddenLanguages.isNotEmpty() && language(item) in organize.hiddenLanguages) return false
            val hidesQuality = organize.hiddenQualities.isNotEmpty() && item.kind == MediaKind.LIVE
            return !(hidesQuality && ContentTags.quality(item.name) in organize.hiddenQualities)
        }
    }
}
