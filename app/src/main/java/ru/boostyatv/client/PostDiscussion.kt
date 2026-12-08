package ru.boostyatv.client


import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ReactionsBar(
    reactions: Reactions,
    pending: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = BoostyTheme.palette
    val ranked = remember(reactions) { reactions.rankedTypes() }
    val selectedType = remember(reactions) {
        Reactions.Type.values().firstOrNull { it.code == reactions.selected() }
    }
    val buttonLabel = if (selectedType != null) {
        "${selectedType.emoji} ${selectedType.label(context)}"
    } else {
        stringResource(R.string.post_reaction_button)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BoostyButton(
            text = buttonLabel,
            primary = false,
            enabled = !pending,
            onClick = onClick,
        )
        if (ranked.isNotEmpty()) {
            Text(
                text = ranked.take(6).joinToString("   ") { "${it.emoji}\u00a0${reactions.count(it)}" },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun CommentCard(
    post: Post,
    comment: BoostyApi.Comment,
    showReplies: Boolean,
    expanded: Boolean,
    replyFeed: CommentsFeed?,
    localReactions: Map<String, Reactions>,
    pendingReactions: Map<String, Boolean>,
    onToggleReplies: () -> Unit,
    onLoadMoreReplies: (String) -> Unit,
    onRetryReplies: () -> Unit,
    onReply: (() -> Unit)? = null,
    onOpenReactionPicker: (String, Reactions) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    var focused by remember { mutableStateOf(false) }

    val bg by animateColorAsState(
        targetValue = when {
            focused -> palette.surfaceFocused
            isTv -> palette.background.copy(alpha = 0.72f)
            else -> palette.surface
        },
        animationSpec = tween(140),
        label = "commentBg",
    )

    val authorHeader = remember(comment.id(), configuration) {
        val name = comment.author().ifEmpty { resources.getString(R.string.post_author_unknown) }
        if (comment.created() > 0L) {
            val locale = configuration.locales[0]
            "$name  ·  ${DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(comment.created() * 1000L))}"
        } else {
            name
        }
    }

    val hasInteractiveChildren = (!post.reactionsDisabled() && comment.reactionId().isNotEmpty()) ||
        (showReplies && comment.id() > 0L && (comment.replyCount() > 0 || onReply != null))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(bg)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) palette.focusRing else palette.hairline,
                shape = ControlShape,
            )
            .onFocusChanged { focused = it.hasFocus }
            .then(if (isTv && !hasInteractiveChildren) Modifier.focusable() else Modifier)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BoostyAvatar(url = comment.authorAvatar(), size = if (isTv) 32.dp else 28.dp)
            Text(
                text = authorHeader,
                style = MaterialTheme.typography.titleSmall,
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        comment.blocks().forEach { block ->
            if (block.kind() == "text") {
                Text(
                    text = block.text(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.ink.copy(alpha = 0.92f),
                )
            } else if (block.kind() == "image") {
                BoostyArtworkImage(
                    url = block.image(),
                    size = Artwork.THUMBNAIL,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(ControlShape),
                )
            }
        }

        if (!post.reactionsDisabled() && comment.reactionId().isNotEmpty()) {
            ReactionsBar(
                reactions = localReactions[comment.reactionId()] ?: comment.reactions(),
                pending = pendingReactions[comment.reactionId()] == true,
                onClick = { onOpenReactionPicker(comment.reactionId(), comment.reactions()) },
            )
        }

        if (showReplies && comment.id() > 0L && (comment.replyCount() > 0 || onReply != null)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (comment.replyCount() > 0) {
                    BoostyButton(
                        text = if (expanded) {
                            stringResource(R.string.post_collapse_replies)
                        } else {
                            stringResource(R.string.post_replies, comment.replyCount())
                        },
                        primary = false,
                        onClick = onToggleReplies,
                    )
                }
                if (onReply != null && !post.commentsDenied()) {
                    BoostyButton(
                        text = stringResource(R.string.post_comment_reply),
                        primary = false,
                        onClick = onReply,
                    )
                }
            }
            if (expanded) {
                Column(
                    modifier = Modifier.padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val feed = replyFeed ?: CommentsFeed()
                    if (feed.loading && feed.items.isEmpty()) {
                        CommentSkeleton()
                    } else if (feed.items.isEmpty() && !feed.failed && feed.loadedOnce) {
                        Text(
                            text = stringResource(R.string.post_no_replies),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted,
                        )
                    } else {
                        feed.items.forEach { reply ->
                            CommentCard(
                                post = post,
                                comment = reply,
                                showReplies = false,
                                expanded = false,
                                replyFeed = null,
                                localReactions = localReactions,
                                pendingReactions = pendingReactions,
                                onToggleReplies = {},
                                onLoadMoreReplies = {},
                                onRetryReplies = {},
                                onOpenReactionPicker = onOpenReactionPicker,
                            )
                        }
                    }
                    if (feed.failed) {
                        BoostyButton(
                            text = stringResource(R.string.error_load_failed),
                            primary = false,
                            onClick = onRetryReplies,
                        )
                    } else if (feed.next.isNotEmpty()) {
                        BoostyButton(
                            text = if (feed.loading) stringResource(R.string.loading) else stringResource(R.string.loading_more),
                            primary = false,
                            enabled = !feed.loading,
                            onClick = { onLoadMoreReplies(feed.next) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CommentSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(BoostyTheme.palette.surfaceElevated.copy(alpha = 0.5f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ShimmerBox(modifier = Modifier.size(28.dp), shape = PillShape)
            ShimmerBox(modifier = Modifier.width(120.dp).height(12.dp), shape = RoundedCornerShape(6.dp))
        }
        ShimmerBox(modifier = Modifier.fillMaxWidth(0.92f).height(12.dp), shape = RoundedCornerShape(6.dp))
        ShimmerBox(modifier = Modifier.fillMaxWidth(0.65f).height(12.dp), shape = RoundedCornerShape(6.dp))
    }
}
