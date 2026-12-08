package ru.boostyatv.client

/**
 * Bridges between the screen backends and [BoostyApi]. Every request goes through
 * the activity's background runners, so a result is dropped when the activity or
 * the session that issued it is already gone.
 */
internal class AppBackends(
    val feed: FeedBackend,
    val authors: AuthorsBackend,
    val post: PostBackend,
    val login: LoginBackend,
)

internal fun MainActivity.createBackends(): AppBackends = AppBackends(
    feed = object : FeedBackend {
        override fun loadLiveStreams(author: String?, onDone: (List<LiveStream>?) -> Unit) {
            readInBackground(
                request = { api.liveStreams(author) },
                done = onDone,
                failed = { onDone(null) },
            )
        }

        override fun loadPosts(
            author: String?,
            offset: String,
            query: String,
            tags: String,
            onSuccess: (BoostyApi.Page) -> Unit,
            onError: (Exception) -> Unit,
        ) {
            readInBackground(
                request = { api.posts(author, offset, query, tags) },
                done = onSuccess,
                failed = onError,
            )
        }

        override fun loadTags(
            author: String,
            onSuccess: (List<BoostyApi.Tag>) -> Unit,
            onError: (String) -> Unit,
        ) {
            perform(
                request = { api.tags(author) },
                done = onSuccess,
                failed = onError,
            )
        }
    },
    authors = object : AuthorsBackend {
        override fun loadAuthors(
            offset: Int,
            onSuccess: (BoostyApi.Authors) -> Unit,
            onError: (String) -> Unit,
        ) {
            readInBackground(
                request = { api.authors(offset) },
                done = onSuccess,
                failed = { onError(errorText(it)) },
            )
        }
    },
    post = object : PostBackend {
        override fun loadComments(
            post: Post,
            parent: Long,
            offset: String,
            onSuccess: (BoostyApi.Comments) -> Unit,
            onError: () -> Unit,
        ) {
            readInBackground(
                request = { api.comments(post, parent, offset) },
                done = onSuccess,
                failed = { onError() },
            )
        }

        override fun loadReactionTypes(
            slug: String,
            onSuccess: (List<Reactions.Type>) -> Unit,
            onError: () -> Unit,
        ) {
            readInBackground(
                request = { api.reactionTypes(slug) },
                done = onSuccess,
                failed = { onError() },
            )
        }

        override fun setReaction(
            post: Post,
            commentId: String,
            choice: String,
            onSuccess: () -> Unit,
            onError: () -> Unit,
        ) {
            readInBackground(
                request = {
                    api.setReaction(post, commentId, choice)
                    true
                },
                done = { onSuccess() },
                failed = { onError() },
            )
        }

        override fun addComment(
            post: Post,
            replyToIntId: Long,
            text: String,
            onSuccess: (BoostyApi.Comment) -> Unit,
            onError: () -> Unit,
        )        {
            readInBackground(
                request = { api.addComment(post, replyToIntId, text) },
                done = onSuccess,
                failed = { onError() },
            )
        }
    },
    login = object : LoginBackend {
        override val api: BoostyApi get() = this@createBackends.api
        override val busy: Boolean get() = this@createBackends.busy

        override fun sendCode(
            phone: String,
            pairSender: TvPairing.Sender?,
            onSuccess: (BoostyApi.Challenge) -> Unit,
            onError: (String) -> Unit,
        ) {
            perform(
                request = { if (pairSender == null) api.sendCode(phone) else pairSender.sendCode(phone) },
                done = onSuccess,
                failed = onError,
            )
        }

        override fun confirmCode(
            challenge: BoostyApi.Challenge,
            code: String,
            pairSender: TvPairing.Sender?,
            onSuccess: () -> Unit,
            onError: (String) -> Unit,
        ) {
            perform(
                request = {
                    if (pairSender == null) api.confirm(challenge, code)
                    else pairSender.confirm(code)
                    true
                },
                done = { onSuccess() },
                failed = onError,
            )
        }

        override fun finishWebLogin(
            session: WebSession,
            pairSender: TvPairing.Sender?,
            onSuccess: () -> Unit,
            onError: (String) -> Unit,
        ) {
            perform(
                request = {
                    if (pairSender == null) api.importWebSession(session)
                    else pairSender.transfer(session)
                    true
                },
                done = { onSuccess() },
                failed = onError,
            )
        }

        override fun transferCurrentAccess(
            invitation: TvPairing.Sender,
            onSuccess: () -> Unit,
            onError: (String) -> Unit,
        ) {
            perform(
                request = {
                    invitation.transferAccess(api.shareAccess())
                    true
                },
                done = { onSuccess() },
                failed = onError,
            )
        }
    },
)
