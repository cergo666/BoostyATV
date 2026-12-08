package ru.boostyatv.client


import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal interface PostBackend {
    fun loadComments(
        post: Post,
        parent: Long,
        offset: String,
        onSuccess: (BoostyApi.Comments) -> Unit,
        onError: () -> Unit,
    )

    fun loadReactionTypes(
        slug: String,
        onSuccess: (List<Reactions.Type>) -> Unit,
        onError: () -> Unit,
    )

    fun setReaction(
        post: Post,
        commentId: String,
        choice: String,
        onSuccess: () -> Unit,
        onError: () -> Unit,
    )

    fun addComment(
        post: Post,
        replyToIntId: Long,
        text: String,
        onSuccess: (BoostyApi.Comment) -> Unit,
        onError: () -> Unit,
    )
}

private data class ReactionPickerRequest(
    val commentId: String,
    val initial: Reactions,
    val types: List<Reactions.Type>,
)

internal data class CommentsFeed(
    val items: List<BoostyApi.Comment> = emptyList(),
    val next: String = "",
    val loading: Boolean = false,
    val failed: Boolean = false,
    val loadedOnce: Boolean = false,
)

@Composable
internal fun PostScreenView(
    post: Post,
    backend: PostBackend,
    watchHistory: WatchHistory,
    progressRevision: Int,
    isSaved: Boolean = false,
    onToggleSave: () -> Unit = {},
    onToggleWatched: (Post.Block, Boolean) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onOpenPlayer: (Post, Post.Block, Boolean) -> Unit,
    onPlayFromPlaylist: (Post, Post.Block) -> Unit,
    onOpenTag: (Post, BoostyApi.Tag) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    val scope = rememberCoroutineScope()
    val playlist = remember(post) { PostPlaylist.videos(post) }
    var showPlaylist by rememberSaveable(post.id()) { mutableStateOf(false) }

    val hasComments = post.allowed() && !post.commentsDenied() && post.slug().isNotEmpty()
    val localReactions = remember(post.id()) { mutableStateMapOf<String, Reactions>() }
    val pendingReactions = remember(post.id()) { mutableStateMapOf<String, Boolean>() }
    var reactionPicker by remember(post.id()) { mutableStateOf<ReactionPickerRequest?>(null) }
    var commentComposerParent by rememberSaveable(post.id()) { mutableStateOf<Long?>(null) }
    var commentSendFailed by remember(post.id()) { mutableStateOf(false) }
    var sendingComment by remember(post.id()) { mutableStateOf(false) }

    var rootComments by remember(post.id()) { mutableStateOf(CommentsFeed()) }
    val replyThreads = remember(post.id()) { mutableStateMapOf<Long, CommentsFeed>() }
    val expandedReplies = remember(post.id()) { mutableStateMapOf<Long, Boolean>() }

    val primaryPlayFocus = remember(post.id()) { FocusRequester() }
    val phoneListState = rememberLazyListState()

    fun fetchComments(parent: Long, offset: String) {
        if (parent == 0L) {
            if (rootComments.loading) return
            rootComments = rootComments.copy(loading = true, failed = false)
        } else {
            val current = replyThreads[parent] ?: CommentsFeed()
            if (current.loading) return
            replyThreads[parent] = current.copy(loading = true, failed = false)
        }
        backend.loadComments(
            post = post,
            parent = parent,
            offset = offset,
            onSuccess = { page ->
                if (parent == 0L) {
                    rootComments = CommentsFeed(
                        items = (rootComments.items + page.items()).distinctBy { it.id() },
                        next = page.next(),
                        loading = false,
                        failed = false,
                        loadedOnce = true,
                    )
                } else {
                    val current = replyThreads[parent] ?: CommentsFeed()
                    replyThreads[parent] = CommentsFeed(
                        items = (current.items + page.items()).distinctBy { it.id() },
                        next = page.next(),
                        loading = false,
                        failed = false,
                        loadedOnce = true,
                    )
                }
            },
            onError = {
                if (parent == 0L) {
                    rootComments = rootComments.copy(loading = false, failed = true)
                } else {
                    val current = replyThreads[parent] ?: CommentsFeed()
                    replyThreads[parent] = current.copy(loading = false, failed = true)
                }
            },
        )
    }

    fun requestReactionPicker(commentId: String, initial: Reactions) {
        if (pendingReactions[commentId] == true) return
        pendingReactions[commentId] = true
        backend.loadReactionTypes(
            slug = post.slug(),
            onSuccess = { types ->
                pendingReactions.remove(commentId)
                if (types.isEmpty()) {
                    Toast.makeText(context, resources.getString(R.string.post_reaction_disabled), Toast.LENGTH_SHORT).show()
                } else {
                    reactionPicker = ReactionPickerRequest(commentId, initial, types)
                }
            },
            onError = {
                pendingReactions.remove(commentId)
                Toast.makeText(context, resources.getString(R.string.post_reaction_load_failed), Toast.LENGTH_LONG).show()
            },
        )
    }

    LaunchedEffect(post.id(), hasComments) {
        if (hasComments && !rootComments.loadedOnce && !rootComments.loading) {
            fetchComments(0L, "")
        }
        if (isTv) {
            runCatching { primaryPlayFocus.requestFocus() }
        }
    }

    val featuredIndex = remember(post, isTv) {
        if (!isTv) -1 else post.blocks().indexOfFirst { it.sources().isNotEmpty() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        // Atmospheric hero backdrop from post cover
        if (post.cover().isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isTv) 320.dp else 240.dp),
            ) {
                BoostyArtworkImage(
                    url = post.cover(),
                    size = Artwork.THUMBNAIL,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.22f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    palette.background.copy(alpha = 0.25f),
                                    palette.background.copy(alpha = 0.85f),
                                    palette.background,
                                ),
                            )
                        )
                )
            }
        }

        if (isTv) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 40.dp, vertical = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                val articleModifier = if (hasComments) {
                    Modifier.weight(3f).fillMaxHeight()
                } else {
                    Modifier.fillMaxWidth().widthIn(max = 820.dp).fillMaxHeight()
                }
                Box(
                    modifier = if (hasComments) articleModifier else Modifier.fillMaxSize(),
                    contentAlignment = if (hasComments) Alignment.TopStart else Alignment.TopCenter,
                ) {
                    Column(
                        modifier = (if (hasComments) Modifier.fillMaxSize() else Modifier.widthIn(max = 820.dp).fillMaxHeight())
                            .verticalScroll(rememberScrollState()),
                    ) {
                        PostHeaderRow(
                            post = post,
                            showBack = true,
                            isSaved = isSaved,
                            onToggleSave = onToggleSave,
                            onBack = onBack,
                        )
                        Spacer(Modifier.height(14.dp))
                        PostArticleContent(
                            post = post,
                            featuredIndex = featuredIndex,
                            watchHistory = watchHistory,
                            progressRevision = progressRevision,
                            primaryPlayFocus = primaryPlayFocus,
                            localReactions = localReactions,
                            pendingReactions = pendingReactions,
                            onOpenPlayer = onOpenPlayer,
                            onOpenTag = onOpenTag,
                            onToggleWatched = onToggleWatched,
                            onOpenPlaylist = if (playlist.size > 1) ({ showPlaylist = true }) else null,
                            onOpenReactionPicker = ::requestReactionPicker,
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }

                if (hasComments) {
                    Column(
                        modifier = Modifier
                            .weight(2f)
                            .fillMaxHeight()
                            .clip(SheetShape)
                            .background(palette.surface.copy(alpha = 0.92f))
                            .border(1.dp, palette.hairline, SheetShape)
                            .padding(18.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.post_comments),
                                style = MaterialTheme.typography.titleLarge,
                                color = palette.ink,
                            )
                            BoostyIconButton(
                                iconRes = R.drawable.ic_send,
                                contentDescription = stringResource(R.string.post_comment_write),
                                onClick = { commentComposerParent = 0L },
                                size = 38.dp,
                                iconSize = 18.dp,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (rootComments.loading && rootComments.items.isEmpty()) {
                                items(4) { CommentSkeleton() }
                            } else if (rootComments.items.isEmpty() && !rootComments.loading && !rootComments.failed) {
                                item {
                                    Text(
                                        text = stringResource(R.string.post_no_comments),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.muted,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            } else {
                                items(rootComments.items, key = { it.id() }) { comment ->
                                    CommentCard(
                                        post = post,
                                        comment = comment,
                                        showReplies = true,
                                        expanded = expandedReplies[comment.id()] == true,
                                        replyFeed = replyThreads[comment.id()],
                                        localReactions = localReactions,
                                        pendingReactions = pendingReactions,
                                        onToggleReplies = {
                                            val opening = expandedReplies[comment.id()] != true
                                            expandedReplies[comment.id()] = opening
                                            val existing = replyThreads[comment.id()]
                                            if (opening && (existing == null || (!existing.loadedOnce && !existing.loading))) {
                                                fetchComments(comment.id(), "")
                                            }
                                        },
                                        onLoadMoreReplies = { nextOffset -> fetchComments(comment.id(), nextOffset) },
                                        onRetryReplies = { fetchComments(comment.id(), "") },
                                        onReply = { commentComposerParent = comment.id() },
                                        onOpenReactionPicker = ::requestReactionPicker,
                                    )
                                }
                            }
                            if (rootComments.failed) {
                                item {
                                    BoostyButton(
                                        text = stringResource(R.string.error_load_failed),
                                        onClick = { fetchComments(0L, rootComments.next) },
                                        primary = false,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else if (rootComments.next.isNotEmpty()) {
                                item {
                                    BoostyButton(
                                        text = if (rootComments.loading) {
                                            stringResource(R.string.loading)
                                        } else {
                                            stringResource(R.string.loading_more)
                                        },
                                        onClick = { fetchComments(0L, rootComments.next) },
                                        primary = false,
                                        enabled = !rootComments.loading,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                ScreenToolbar(
                    title = stringResource(R.string.post_title),
                    showBack = true,
                    onBack = onBack,
                    actions = {
                        if (hasComments) {
                            BoostyButton(
                                text = stringResource(R.string.post_comments),
                                onClick = {
                                    scope.launch { phoneListState.animateScrollToItem(1) }
                                },
                                primary = false,
                            )
                        }
                    },
                )

                LazyColumn(
                    state = phoneListState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    item(key = "post_article") {
                        Column {
                            PostHeaderRow(
                                post = post,
                                showBack = false,
                                isSaved = isSaved,
                                onToggleSave = onToggleSave,
                                onBack = onBack,
                            )
                            Spacer(Modifier.height(14.dp))
                            PostArticleContent(
                                post = post,
                                featuredIndex = -1,
                                watchHistory = watchHistory,
                                progressRevision = progressRevision,
                                primaryPlayFocus = primaryPlayFocus,
                                localReactions = localReactions,
                                pendingReactions = pendingReactions,
                                onOpenPlayer = onOpenPlayer,
                                onOpenTag = onOpenTag,
                                onToggleWatched = onToggleWatched,
                                onOpenPlaylist = if (playlist.size > 1) ({ showPlaylist = true }) else null,
                                onOpenReactionPicker = ::requestReactionPicker,
                            )
                        }
                    }

                    if (hasComments) {
                        item(key = "comments_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.post_comments),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = palette.ink,
                                )
                                BoostyButton(
                                    text = stringResource(R.string.post_comment_write),
                                    iconRes = R.drawable.ic_send,
                                    primary = false,
                                    enabled = !sendingComment,
                                    onClick = { commentComposerParent = 0L },
                                )
                            }
                        }
                        if (rootComments.loading && rootComments.items.isEmpty()) {
                            items(3) { CommentSkeleton() }
                        } else if (rootComments.items.isEmpty() && !rootComments.loading && !rootComments.failed) {
                            item {
                                Text(
                                    text = stringResource(R.string.post_no_comments),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.muted,
                                )
                            }
                        } else {
                            items(rootComments.items, key = { it.id() }) { comment ->
                                CommentCard(
                                    post = post,
                                    comment = comment,
                                    showReplies = true,
                                    expanded = expandedReplies[comment.id()] == true,
                                    replyFeed = replyThreads[comment.id()],
                                    localReactions = localReactions,
                                    pendingReactions = pendingReactions,
                                    onToggleReplies = {
                                        val opening = expandedReplies[comment.id()] != true
                                        expandedReplies[comment.id()] = opening
                                        val existing = replyThreads[comment.id()]
                                        if (opening && (existing == null || (!existing.loadedOnce && !existing.loading))) {
                                            fetchComments(comment.id(), "")
                                        }
                                    },
                                    onLoadMoreReplies = { nextOffset -> fetchComments(comment.id(), nextOffset) },
                                    onRetryReplies = { fetchComments(comment.id(), "") },
                                    onReply = { commentComposerParent = comment.id() },
                                    onOpenReactionPicker = ::requestReactionPicker,
                                )
                            }
                        }
                        if (rootComments.failed) {
                            item {
                                BoostyButton(
                                    text = stringResource(R.string.error_load_failed),
                                    onClick = { fetchComments(0L, rootComments.next) },
                                    primary = false,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else if (rootComments.next.isNotEmpty()) {
                            item {
                                BoostyButton(
                                    text = if (rootComments.loading) {
                                        stringResource(R.string.loading)
                                    } else {
                                        stringResource(R.string.loading_more)
                                    },
                                    onClick = { fetchComments(0L, rootComments.next) },
                                    primary = false,
                                    enabled = !rootComments.loading,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }

    if (showPlaylist && playlist.size > 1) {
        PostPlaylistSheet(
            videos = playlist,
            currentIndex = null,
            onSelect = { index ->
                showPlaylist = false
                onPlayFromPlaylist(post, playlist[index])
            },
            onDismiss = { showPlaylist = false },
        )
    }

    commentComposerParent?.let { parentId ->
        BoostyTextInputDialog(
            title = stringResource(if (parentId > 0L) R.string.post_comment_reply else R.string.post_comment_write),
            initialValue = "",
            placeholder = stringResource(R.string.post_comment_hint),
            confirmLabel = stringResource(R.string.post_comment_send),
            submitting = sendingComment,
            errorText = if (commentSendFailed) stringResource(R.string.post_comment_failed) else null,
            onConfirm = { raw ->
                val text = raw.trim()
                if (text.isEmpty() || sendingComment) return@BoostyTextInputDialog
                commentSendFailed = false
                sendingComment = true
                backend.addComment(
                    post = post,
                    replyToIntId = parentId,
                    text = text,
                    onSuccess = { created ->
                        sendingComment = false
                        commentComposerParent = null
                        if (parentId == 0L) {
                            rootComments = rootComments.copy(
                                items = listOf(created) + rootComments.items,
                                loadedOnce = true,
                            )
                        } else {
                            expandedReplies[parentId] = true
                            val existing = replyThreads[parentId] ?: CommentsFeed()
                            replyThreads[parentId] = existing.copy(
                                items = existing.items + created,
                                loadedOnce = true,
                            )
                        }
                        Toast.makeText(context, resources.getString(R.string.post_comment_sent), Toast.LENGTH_SHORT).show()
                    },
                    onError = {
                        sendingComment = false
                        commentSendFailed = true
                    },
                )
            },
            onDismiss = {
                if (!sendingComment) {
                    commentComposerParent = null
                    commentSendFailed = false
                }
            },
        )
    }

    reactionPicker?.let { request ->
        val currentState = localReactions[request.commentId] ?: request.initial
        BoostyOverlaySheet(
            title = stringResource(R.string.post_reaction_dialog_title),
            onDismiss = { reactionPicker = null },
        ) {
            request.types.forEach { type ->
                val isSelected = type.code == currentState.selected()
                BoostySheetOption(
                    label = "${type.emoji}  ${type.label(context)}",
                    selected = isSelected,
                    onClick = {
                        reactionPicker = null
                        val choice = if (isSelected) "" else type.code
                        if (pendingReactions[request.commentId] == true) return@BoostySheetOption
                        pendingReactions[request.commentId] = true
                        backend.setReaction(
                            post = post,
                            commentId = request.commentId,
                            choice = choice,
                            onSuccess = {
                                localReactions[request.commentId] = currentState.withSelected(choice)
                                pendingReactions.remove(request.commentId)
                            },
                            onError = {
                                pendingReactions.remove(request.commentId)
                                Toast.makeText(
                                    context,
                                    resources.getString(R.string.post_reaction_save_failed),
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                        )
                    },
                )
            }
            if (currentState.selected().isNotEmpty()) {
                BoostySheetOption(
                    label = stringResource(R.string.post_reaction_remove),
                    danger = true,
                    onClick = {
                        reactionPicker = null
                        if (pendingReactions[request.commentId] == true) return@BoostySheetOption
                        pendingReactions[request.commentId] = true
                        backend.setReaction(
                            post = post,
                            commentId = request.commentId,
                            choice = "",
                            onSuccess = {
                                localReactions[request.commentId] = currentState.withSelected("")
                                pendingReactions.remove(request.commentId)
                            },
                            onError = {
                                pendingReactions.remove(request.commentId)
                                Toast.makeText(
                                    context,
                                    resources.getString(R.string.post_reaction_save_failed),
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                        )
                    },
                )
            }
        }
    }
}

