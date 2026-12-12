package ru.boostyatv.client


import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchStrategy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal interface FeedBackend {
    fun loadLiveStreams(author: String?, onDone: (List<LiveStream>?) -> Unit)

    fun loadPosts(
        author: String?,
        offset: String,
        query: String,
        tags: String,
        onSuccess: (BoostyApi.Page) -> Unit,
        onError: (Exception) -> Unit,
    )

    fun loadTags(
        author: String,
        onSuccess: (List<BoostyApi.Tag>) -> Unit,
        onError: (String) -> Unit,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Stable
internal class FeedState(
    val author: String?,
    val title: String?,
    private val backend: FeedBackend,
) {
    val gridState = LazyGridState(
        prefetchStrategy = LazyGridPrefetchStrategy(nestedPrefetchItemCount = 4),
    )
    val visible = mutableStateListOf<Post>()
    var liveStreams by mutableStateOf<List<LiveStream>>(emptyList())
        private set
    var liveStreamsFailed by mutableStateOf(false)
        private set
    private var loadingLiveStreams = false
    private val loaded = ArrayList<Post>()
    private val seen = HashSet<String>()
    private val requested = HashSet<String>()

    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var next by mutableStateOf("")
        private set
    var videosOnly by mutableStateOf(false)
        private set
    var search by mutableStateOf("")
        private set
    var selectedTags by mutableStateOf<Set<String>>(emptySet())
        private set
    var channelTags by mutableStateOf<List<BoostyApi.Tag>?>(null)
    var linkedTag by mutableStateOf<BoostyApi.Tag?>(null)
    var errorMessage by mutableStateOf<String?>(null)
    var pendingScroll by mutableIntStateOf(-1)
    private var generation = 0
    private var initialized = false

    fun unfiltered(): Boolean = search.isEmpty() && selectedTags.isEmpty() && !videosOnly

    fun scrollPosition(): Int = gridState.firstVisibleItemIndex

    fun ensureLoaded(initialTag: BoostyApi.Tag? = null) {
        if (initialized) return
        initialized = true
        if (initialTag != null) {
            linkedTag = initialTag
            selectedTags = linkedSetOf(initialTag.id())
        }
        load("")
    }

    fun openTag(tag: BoostyApi.Tag) {
        initialized = true
        linkedTag = tag
        selectedTags = linkedSetOf(tag.id())
        reload(userPull = false)
    }

    fun refreshLiveStreams() {
        if (loadingLiveStreams) return
        loadingLiveStreams = true
        backend.loadLiveStreams(author) { streams ->
            loadingLiveStreams = false
            liveStreamsFailed = streams == null
            if (streams != null) {
                val now = System.currentTimeMillis() / 1000L
                liveStreams = streams.filter { it.visible(now) }
                    .sortedWith(compareByDescending<LiveStream> { it.online() }.thenBy { it.publishTime() })
            }
        }
    }

    fun reload(userPull: Boolean = false) {
        refreshLiveStreams()
        initialized = true
        pendingScroll = -1
        generation++
        loaded.clear()
        seen.clear()
        requested.clear()
        visible.clear()
        next = ""
        loading = false
        refreshing = userPull
        failed = false
        errorMessage = null
        load("")
    }

    fun setVideosOnlyFilter(onlyVideos: Boolean) {
        if (videosOnly == onlyVideos) return
        videosOnly = onlyVideos
        visible.clear()
        for (post in loaded) {
            if (matches(post)) visible.add(post)
        }
        maybeLoadMore(lastVisibleIndex = 0)
    }

    fun applySearch(query: String) {
        search = query.trim()
        reload(userPull = false)
    }

    fun applyTags(tags: Set<String>) {
        selectedTags = LinkedHashSet(tags)
        reload(userPull = false)
    }

    fun clearFilters() {
        search = ""
        selectedTags = emptySet()
        reload(userPull = false)
    }

    fun loadTagsIfNeeded(onReady: (List<BoostyApi.Tag>) -> Unit) {
        val slug = author ?: return
        val cached = channelTags
        if (cached != null) {
            onReady(cached)
            return
        }
        errorMessage = null
        backend.loadTags(
            author = slug,
            onSuccess = { tags ->
                channelTags = tags
                onReady(tags)
            },
            onError = { message ->
                errorMessage = message
            },
        )
    }

    fun retry() {
        if (failed) load(next)
    }

    fun maybeLoadMore(lastVisibleIndex: Int, prefetchThreshold: Int = 8) {
        if (loading || failed || next.isEmpty()) return
        if (pendingScroll > visible.size || visible.isEmpty() || lastVisibleIndex >= visible.size - prefetchThreshold) {
            load(next)
        }
    }

    private fun matches(post: Post): Boolean = FeedFilter.matches(post, search, videosOnly)

    fun load(offset: String) {
        if (loading || !requested.add(offset)) return
        loading = true
        failed = false
        val requestGeneration = generation
        val query = search
        val tagsParam = selectedTags.joinToString(",")
        backend.loadPosts(
            author = author,
            offset = offset,
            query = query,
            tags = tagsParam,
            onSuccess = { page ->
                if (requestGeneration != generation) return@loadPosts
                for (post in page.posts()) {
                    if (seen.add(post.id())) {
                        loaded.add(post)
                        if (matches(post)) visible.add(post)
                    }
                }
                next = if (requested.contains(page.next())) "" else page.next()
                loading = false
                refreshing = false
                if (visible.isEmpty() && next.isNotEmpty()) {
                    load(next)
                } else if (pendingScroll > visible.size && next.isNotEmpty()) {
                    load(next)
                }
            },
            onError = {
                if (requestGeneration != generation) return@loadPosts
                requested.remove(offset)
                next = offset
                loading = false
                refreshing = false
                failed = true
            },
        )
    }

    fun activeFiltersSummary(context: Context): String {
        val parts = ArrayList<String>()
        if (search.isNotEmpty()) {
            parts.add(context.getString(R.string.feed_filter_search, search))
        }
        val knownTags = channelTags
        if (knownTags != null) {
            for (tag in knownTags) {
                if (selectedTags.contains(tag.id())) {
                    parts.add(context.getString(R.string.feed_filter_tag, tag.name()))
                }
            }
        } else {
            val linked = linkedTag
            if (linked != null && selectedTags.contains(linked.id())) {
                parts.add(context.getString(R.string.feed_filter_tag, linked.name()))
            }
        }
        return parts.joinToString("  ·  ")
    }
}


internal data class FeedViewport(
    val first: Int,
    val last: Int,
    val backwards: Boolean,
    val count: Int,
    val loading: Boolean,
    val next: String,
) {
    fun prefetchIndices(limit: Int): IntProgression =
        if (backwards) (first - 1) downTo maxOf(0, first - limit)
        else (last + 1)..minOf(count - 1, last + limit)
}
