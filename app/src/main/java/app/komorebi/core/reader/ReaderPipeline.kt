package app.komorebi.core.reader

import app.komorebi.core.web.PagesPayload

/**
 * The §12 decision core of the native reader (issue #18) — pure and
 * testable. Accumulates page images across the chapter's `next` pagination,
 * caps the totals honestly, and fails only when a page yields zero images
 * (broken selectors) so the UI falls back to Level 0 (embed).
 */
class ReaderPipeline(
    /** §8.5/§14 sanity caps: no runaway pagination or unbounded image lists. */
    private val maxPageLoads: Int = DEFAULT_MAX_PAGE_LOADS,
    private val maxImages: Int = DEFAULT_MAX_IMAGES,
) {
    val images = mutableListOf<String>()
    var nextChapterUrl: String? = null
        private set
    var pageLoads: Int = 0
        private set

    /** What the loader must do after a `pages` payload arrives. */
    sealed interface Decision {
        /** Follow the chapter pagination to this URL. */
        data class Continue(val url: String) : Decision
        data class Complete(val pages: List<String>, val nextChapterUrl: String?) : Decision
        data object Failed : Decision
    }

    fun onPages(payload: PagesPayload): Decision {
        pageLoads++
        if (payload.urls.isEmpty()) {
            return if (images.isEmpty()) {
                // First page with no images: selectors are broken (§12).
                Decision.Failed
            } else {
                // Pagination page with no images: keep what we already have.
                Decision.Complete(images.toList(), nextChapterUrl)
            }
        }
        payload.urls.forEach { url ->
            if (images.size < maxImages && url !in images) images.add(url)
        }
        payload.nextChapterUrl?.takeIf { nextChapterUrl == null }?.let { nextChapterUrl = it }
        val next = payload.nextUrl
        return if (next != null && pageLoads < maxPageLoads) {
            Decision.Continue(next)
        } else {
            Decision.Complete(images.toList(), nextChapterUrl)
        }
    }

    companion object {
        const val DEFAULT_MAX_PAGE_LOADS = 20
        const val DEFAULT_MAX_IMAGES = 500
    }
}
