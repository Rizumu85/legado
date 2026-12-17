package io.legado.app.ui.book.read

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ShapeDrawable
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.legado.app.lib.theme.accentColor
import io.legado.app.help.config.AppConfig
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.DynamicDrawableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.graphics.Canvas
import android.graphics.Paint
import com.bumptech.glide.Priority
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import android.util.Size
import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.legado.app.lib.dialogs.alert
import io.legado.app.utils.hideSoftInput
import io.legado.app.utils.showSoftInput
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.google.android.flexbox.FlexboxLayout
import io.legado.app.R
import io.legado.app.base.BaseDialogFragment
import io.legado.app.constant.AppLog
import io.legado.app.base.adapter.ItemViewHolder
import io.legado.app.base.adapter.RecyclerAdapter
import io.legado.app.data.appDb
import io.legado.app.data.entities.BaseSource
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.exoplayer.ExoPlayerHelper
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.glide.OkHttpModelLoader
import io.legado.app.model.ReadBook
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.analyzeRule.AnalyzeUrl.Companion.getMediaItem
import io.legado.app.model.analyzeRule.ReviewRuleParser
import io.legado.app.model.analyzeRule.ReviewRuleParser.DetailItem as ReviewDetailItem
import io.legado.app.model.jsSource.JsSourceReview
import io.legado.app.ui.book.explore.ExploreShowActivity
import io.legado.app.ui.book.read.config.RizumKeys
import io.legado.app.utils.dpToPx
import io.legado.app.utils.startActivity
import io.legado.app.utils.gone
import io.legado.app.utils.isAbsUrl
import io.legado.app.utils.isDataUrl
import io.legado.app.utils.getCompatColor
import io.legado.app.utils.setLayout
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.visible
import io.legado.app.utils.viewbindingdelegate.viewBinding
import io.legado.app.utils.windowSize
import io.legado.app.databinding.DialogRecyclerViewBinding
import io.legado.app.databinding.ItemReviewCommentBinding
import io.legado.app.ui.widget.dialog.PhotoDialog
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import splitties.systemservices.windowManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class ReviewDetailDialog() : BaseDialogFragment(R.layout.dialog_recycler_view) {

    constructor(
        paragraphNum: Int,
        totalCount: Int,
        chapterIndex: Int,
        paragraphData: String?,
        bookUrl: String,
        sourceKey: String,
        ruleHash: Int,
    ) : this() {
        arguments = Bundle().apply {
            putInt(ARG_PARAGRAPH_NUM, paragraphNum)
            putInt(ARG_TOTAL_COUNT, totalCount)
            putInt(ARG_CHAPTER_INDEX, chapterIndex)
            putString(ARG_PARAGRAPH_DATA, paragraphData)
            putString(ARG_BOOK_URL, bookUrl)
            putString(ARG_SOURCE_KEY, sourceKey)
            putInt(ARG_RULE_HASH, ruleHash)
        }
    }

    /**
     * Rizum: the 段评 bubbles of the page this was opened from (review ids, counts and keys, in reading order), so
     * ←/→ and 1–9 switch between them without closing the window.
     */
    fun setPageReviews(ids: IntArray, counts: IntArray, keys: Array<String?>, quotes: Array<String?>) {
        (arguments ?: Bundle().also { arguments = it }).apply {
            putIntArray(ARG_PAGE_IDS, ids)
            putIntArray(ARG_PAGE_COUNTS, counts)
            putStringArray(ARG_PAGE_KEYS, keys)
            putStringArray(ARG_PAGE_QUOTES, quotes)
        }
    }

    /** Rizum: the commented paragraph's text, shown above the comments. */
    fun setQuote(text: String?) {
        (arguments ?: Bundle().also { arguments = it }).putString(ARG_QUOTE, text)
    }

    private var pageIds = IntArray(0)
    private var pageCounts = IntArray(0)
    private var pageKeys = emptyArray<String?>()
    private var pageQuotes = emptyArray<String?>()
    private var quote = ""
    // Bumped by each first-page load, so a paragraph left while loading does not fill the list.
    private var loadToken = 0

    private val binding by viewBinding(DialogRecyclerViewBinding::bind)
    private val adapter by lazy { ReviewAdapter(requireContext()) }
    private var paragraphNum: Int = 0
    private var totalCount: Int = 0
    private var chapterIndex: Int = 0
    private var paragraphData: String = ""
    private var bookUrl: String = ""
    private var sourceKey: String = ""
    private var ruleHash: Int = 0
    private var isLoading = false
    private var hasMore = true
    private var currentPage = 1
    private var nextPageUrl: String? = null
    private val mainItemIndexByKey = LinkedHashMap<String, Int>()
    private val detailItems = ArrayList<ReviewDetailItem>()
    private val expandedReplyParentKeys = HashSet<String>()
    private val replyLoadingParentKeys = HashSet<String>()
    private val replyExhaustedParentKeys = HashSet<String>()
    private val replyPageByParentKey = HashMap<String, Int>()
    private var hasReplyUrl = false
    private val sourceImageOptions by lazy {
        RequestOptions().set(OkHttpModelLoader.sourceOriginOption, sourceKey)
    }
    private var reviewSource: BaseSource? = null
    private var reviewAudioPlayer: ExoPlayer? = null
    private var currentAudioUrl: String? = null
    private var isAudioPreparing = false
    private var dragStartRawY = 0f
    // Rizum: this window's height, 0 until set: a drag lasts until it closes, so a stray swipe on the handle does
    // not leave every later window short.
    private var lastHeightRatio = 0f
    private var dragStartHeightPx = 0
    private var isDraggingHeight = false
    private var hasDraggedHeight = false
    private val dragTouchSlop by lazy {
        ViewConfiguration.get(requireContext()).scaledTouchSlop
    }
    private val audioPlayerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val previousAudioUrl = currentAudioUrl
            when (playbackState) {
                Player.STATE_BUFFERING -> isAudioPreparing = true
                Player.STATE_READY -> isAudioPreparing = false
                Player.STATE_ENDED -> {
                    isAudioPreparing = false
                    currentAudioUrl = null
                }
            }
            refreshAudioPlaybackUi(previousAudioUrl, currentAudioUrl)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            refreshAudioPlaybackUi(currentAudioUrl, currentAudioUrl)
        }

        override fun onPlayerError(error: PlaybackException) {
            val previousAudioUrl = currentAudioUrl
            isAudioPreparing = false
            currentAudioUrl = null
            AppLog.put("段评语音播放失败\n${error.localizedMessage}", error)
            context?.toastOnUi(error.localizedMessage ?: getString(R.string.load_over_time))
            refreshAudioPlaybackUi(previousAudioUrl, currentAudioUrl)
        }
    }
    private val uiItemDiffCallback = object : DiffUtil.ItemCallback<ReviewUiItem>() {
        override fun areItemsTheSame(oldItem: ReviewUiItem, newItem: ReviewUiItem): Boolean {
            if (oldItem.itemType != newItem.itemType) return false
            if (oldItem.itemType == TYPE_MORE) {
                return oldItem.parentKey == newItem.parentKey
            }
            val oldId = oldItem.id?.takeIf { it.isNotBlank() }
            val newId = newItem.id?.takeIf { it.isNotBlank() }
            if (oldId != null || newId != null) {
                return oldId == newId && oldItem.isReply == newItem.isReply
            }
            return oldItem.isReply == newItem.isReply &&
                    oldItem.parentKey == newItem.parentKey &&
                    oldItem.name == newItem.name &&
                    oldItem.replyToName == newItem.replyToName &&
                    oldItem.content == newItem.content &&
                    oldItem.time == newItem.time &&
                    oldItem.avatar == newItem.avatar &&
                    oldItem.imageUrl == newItem.imageUrl &&
                    oldItem.audioUrl == newItem.audioUrl
        }

        override fun areContentsTheSame(oldItem: ReviewUiItem, newItem: ReviewUiItem): Boolean {
            return oldItem == newItem
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.run {
            setBackgroundDrawableResource(R.color.transparent)
            decorView.setPadding(0, 0, 0, 0)
            val attr = attributes
            attr.dimAmount = 0.16f
            attr.gravity = Gravity.BOTTOM
            attributes = attr
        }
        // Rizum: in 墨水屏 mode BaseDialogFragment swaps the background for a straight top line once started; put the
        // rounded sheet back after it (observers run in the order added).
        if (AppConfig.isEInkMode) {
            lifecycle.addObserver(LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) {
                    view?.setBackgroundResource(R.drawable.rizum_review_sheet_eink)
                }
            })
        }
        // Rizum: on a narrow, short screen the window opens taller, so the quote does not take half of it.
        applyDialogHeightRatio(
            lastHeightRatio.takeIf { it > 0f }
                ?: if (resources.configuration.screenWidthDp < 360) NARROW_HEIGHT_RATIO else DEFAULT_HEIGHT_RATIO
        )
    }

    override fun onResume() {
        super.onResume()
        adapter.upResumed(true)
    }

    override fun onPause() {
        adapter.upResumed(false)
        super.onPause()
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        paragraphNum = arguments?.getInt(ARG_PARAGRAPH_NUM) ?: 0
        totalCount = arguments?.getInt(ARG_TOTAL_COUNT) ?: 0
        chapterIndex = arguments?.getInt(ARG_CHAPTER_INDEX) ?: 0
        paragraphData = arguments?.getString(ARG_PARAGRAPH_DATA).orEmpty()
        bookUrl = arguments?.getString(ARG_BOOK_URL).orEmpty()
        sourceKey = arguments?.getString(ARG_SOURCE_KEY).orEmpty()
        ruleHash = arguments?.getInt(ARG_RULE_HASH) ?: 0
        pageIds = arguments?.getIntArray(ARG_PAGE_IDS) ?: IntArray(0)
        pageCounts = arguments?.getIntArray(ARG_PAGE_COUNTS) ?: IntArray(0)
        pageKeys = arguments?.getStringArray(ARG_PAGE_KEYS) ?: emptyArray()
        pageQuotes = arguments?.getStringArray(ARG_PAGE_QUOTES) ?: emptyArray()
        quote = arguments?.getString(ARG_QUOTE).orEmpty()
        binding.root.setBackgroundResource(R.drawable.rizum_review_sheet)
        binding.dragHandle.visible()
        binding.toolBar.background = null
        binding.toolBar.updateLayoutParams<ViewGroup.LayoutParams> {
            height = 42.dpToPx()
        }
        binding.toolBar.minimumHeight = 0
        binding.toolBar.setPadding(0, 0, 0, 0)
        binding.toolBar.setContentInsetsRelative(6.dpToPx(), 6.dpToPx())
        binding.toolBar.title = ""
        binding.toolBar.subtitle = null
        showCount()
        binding.toolBar.setNavigationIcon(R.drawable.ic_baseline_close)
        binding.toolBar.setNavigationContentDescription(R.string.close)
        binding.toolBar.navigationIcon?.setTint(getCompatColor(R.color.secondaryText))
        binding.toolBar.setNavigationOnClickListener { dismiss() }
        setupHeightDrag()
        setupPageKeys()
        setupSwipe()
        setupComposer()
        preloadStickers()
        val layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.adapter = adapter
        binding.recyclerView.itemAnimator = null
        binding.recyclerView.setFastScrollEnabled(false)
        binding.recyclerView.setTrackVisible(false)
        binding.recyclerView.setBubbleVisible(false)
        binding.recyclerView.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrolled(
                recyclerView: androidx.recyclerview.widget.RecyclerView,
                dx: Int,
                dy: Int
            ) {
                if (dy <= 0) return
                val lastVisible = layoutManager.findLastVisibleItemPosition()
                if (hasMore && !isLoading && lastVisible >= adapter.itemCount - 3) {
                    loadDetailPage(paragraphNum, currentPage + 1, append = true)
                }
            }
        })
        loadDetailPage(paragraphNum, 1, append = false)
    }

    /**
     * Rizum: keys for a keypad phone, matching the reader's. ↑/↓ select a comment, reply or "more replies" row (and
     * load the next page at the end), and so do 0 (held: up, as 0 steps paragraphs in the reader) and 5 (up); OK
     * loads the selected comment's replies. 8, which opens this panel from the reader, closes it; held, it starts a
     * comment when let go. ←/→ and the reader's page keys (按键设置) step through the page's bubbles, the other
     * digits jump to one. * and # are often page keys, so their own actions (the commenter's page, like) take a long
     * press, and a short one steps on release.
     */
    private fun setupPageKeys() {
        dialog?.setOnKeyListener { _, keyCode, event -> onPanelKey(keyCode, event) }
    }

    private fun onPanelKey(keyCode: Int, event: KeyEvent): Boolean {
        // While writing, keys belong to the text field and the input method; Back stops writing.
        if (composer?.hasFocus() == true) {
            if (keyCode != KeyEvent.KEYCODE_BACK) return false
            if (event.action == KeyEvent.ACTION_UP) stopWriting()
            return true
        }
        // OK on 发送 (reached with → from the text field) is the button's.
        val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
        if (ok && sendButton?.isFocused == true) return false
        if (keyCode in tapOrHoldKeys) {
            // The 8 that opened this panel from the reader goes down there and comes up here: not a press of ours.
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) pressedKey = keyCode
            if (pressedKey != keyCode) return true
            if (event.action == KeyEvent.ACTION_UP) pressedKey = 0
            when {
                // A held 8 starts writing once let go, so its repeats do not reach the text field as digits.
                event.action == KeyEvent.ACTION_UP -> when (keyCode) {
                    KeyEvent.KEYCODE_0 -> if (!longPressed) moveSelection(1)
                    KeyEvent.KEYCODE_8 -> if (!longPressed) dismiss() else if (composer != null) {
                        startWriting(selectedItem())
                    }
                    else -> if (!longPressed) bubbleKey(keyCode)
                }
                event.repeatCount == 0 -> longPressed = false
                event.repeatCount == 1 -> {
                    longPressed = true
                    when (keyCode) {
                        KeyEvent.KEYCODE_0 -> moveSelection(-1)
                        KeyEvent.KEYCODE_STAR -> selectedItem()?.let(::openUser)
                        KeyEvent.KEYCODE_POUND -> selectedItem()?.takeIf { it.itemType == TYPE_NORMAL }?.let(::like)
                    }
                }
            }
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) {
            return keyCode in handledKeys
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_5 -> moveSelection(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveSelection(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> openSelectedReplies()
            else -> return bubbleKey(keyCode)
        }
        return true
    }

    private val handledKeys = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_5
    )

    // Keys whose tap and hold do different things, so they act on release or once held.
    private val tapOrHoldKeys = setOf(KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_8)

    // Whether the key being held has done its long-press action, so its release does not do its tap action too.
    private var longPressed = false

    // The tap-or-hold key this panel saw go down, so a release or repeat of one pressed before it opened is ignored.
    private var pressedKey = 0

    /** ← or a page-back key shows the page's previous bubble, → or a page-forward key the next, a digit one of them. */
    private fun bubbleKey(keyCode: Int): Boolean {
        val context = context ?: return false
        if (pageIds.size < 2) return false
        val at = pageIds.indexOf(paragraphNum)
        val to = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, in RizumKeys.keys(context, RizumKeys.Action.PREV) -> at - 1
            KeyEvent.KEYCODE_DPAD_RIGHT, in RizumKeys.keys(context, RizumKeys.Action.NEXT) -> at + 1
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_1
            else -> return false
        }
        if (at >= 0 && to in pageIds.indices && to != at) showParagraph(to)
        return true
    }

    // The selected row, by identity, since rows move when replies load.
    private var selectedKey: String? = null
    private val selectionDrawable by lazy { ColorDrawable(requireContext().getCompatColor(R.color.btn_bg_press)) }

    private fun ReviewUiItem.selectionKey() = "$itemType|$parentKey|$isReply|$id|$floor"

    private fun moveSelection(step: Int) {
        val items = adapter.getItems()
        val layoutManager = binding.recyclerView.layoutManager as LinearLayoutManager
        val old = items.indexOfFirst { it.selectionKey() == selectedKey }
        var i = when {
            old >= 0 -> old
            step > 0 -> layoutManager.findFirstVisibleItemPosition() - 1
            else -> layoutManager.findLastVisibleItemPosition() + 1
        }
        do {
            i += step
        } while (i in items.indices && items[i].itemType == TYPE_QUOTE)
        if (i !in items.indices) {
            if (step > 0 && hasMore && !isLoading) loadDetailPage(paragraphNum, currentPage + 1, append = true)
            if (step < 0) binding.recyclerView.smoothScrollToPosition(0)
            return
        }
        selectedKey = items[i].selectionKey()
        if (old >= 0) adapter.notifyItemChanged(old)
        adapter.notifyItemChanged(i)
        layoutManager.startSmoothScroll(object : LinearSmoothScroller(requireContext()) {
            override fun getVerticalSnapPreference() = SNAP_TO_ANY
        }.apply { targetPosition = i })
    }

    private fun selectedItem() = adapter.getItems().firstOrNull { it.selectionKey() == selectedKey }

    // Rizum: writing. A bar under the list when the source has postReviewUrl (a 段评 on this paragraph);
    // postQuoteUrl, when present too, answers a comment or reply. Both are declared upstream but never used.
    private var composer: EditText? = null
    private var sendButton: View? = null
    private var keyCatcher: View? = null
    private var canReply = false
    private var replyTo: ReviewUiItem? = null
    private var isSending = false

    private fun reviewRule() =
        ReadBook.bookSource?.takeIf { it.getKey() == sourceKey }?.ruleReview?.takeIf { it.enabled }

    private fun setupComposer() {
        if (reviewRule()?.postReviewUrl.isNullOrBlank()) return
        val ctx = requireContext()
        // Back reaches the field before the input method, so one press stops writing: otherwise the first one only
        // hides the keyboard, and the field keeps the keys (8, 0) the panel should get.
        val edit = object : EditText(ctx) {
            override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
                if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyPreIme(keyCode, event)
                if (event.action == KeyEvent.ACTION_UP) stopWriting()
                return true
            }
        }.apply {
            hint = getString(R.string.rizum_review_compose_hint)
            textSize = 15f
            inputType = EditorInfo.TYPE_CLASS_TEXT
            setHorizontallyScrolling(false)
            maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = GradientDrawable().apply {
                setColor(getCompatColor(R.color.rizum_review_reply_bg))
                cornerRadius = 18.dpToPx().toFloat()
            }
            setPadding(14.dpToPx(), 8.dpToPx(), 14.dpToPx(), 8.dpToPx())
            setOnEditorActionListener { _, id, _ ->
                (id == EditorInfo.IME_ACTION_SEND).also { if (it) confirmSend() }
            }
        }
        val send = TextView(ctx).apply {
            text = getString(R.string.rizum_review_send)
            setTextColor(requireContext().accentColor)
            textSize = 15f
            setPadding(12.dpToPx(), 10.dpToPx(), 6.dpToPx(), 10.dpToPx())
            isFocusable = true
            setOnClickListener { confirmSend() }
        }
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10.dpToPx(), 6.dpToPx(), 8.dpToPx(), 8.dpToPx())
            addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(send)
            // Takes the focus once writing stops. The input method, once used here, keeps taking digits and arrows
            // from whatever is focused, even hidden; this view gets them first.
            keyCatcher = object : View(ctx) {
                override fun onKeyPreIme(keyCode: Int, event: KeyEvent) = onPanelKey(keyCode, event)
            }.apply { isFocusable = true }
            addView(keyCatcher, LinearLayout.LayoutParams(1, 1))
        }
        (binding.root as LinearLayout).addView(bar)
        composer = edit
        sendButton = send
        canReply =!reviewRule()?.postQuoteUrl.isNullOrBlank()
    }

    /** Starts writing: a reply to [target] when the source can post replies, else a 段评 on the paragraph. */
    private fun startWriting(target: ReviewUiItem?) {
        val edit = composer ?: return
        replyTo = target?.takeIf { it.itemType == TYPE_NORMAL && !reviewRule()?.postQuoteUrl.isNullOrBlank() }
        edit.hint = replyTo?.let { getString(R.string.rizum_review_reply_hint, it.name.orEmpty()) }
            ?: getString(R.string.rizum_review_compose_hint)
        edit.requestFocus()
        edit.showSoftInput()
    }

    private fun stopWriting() {
        replyTo = null
        composer?.hint = getString(R.string.rizum_review_compose_hint)
        composer?.hideSoftInput()
        if (keyCatcher?.requestFocus() != true) composer?.clearFocus()
    }

    private fun confirmSend() {
        val text = composer?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty() || isSending) return
        val target = replyTo
        val title = target?.let { getString(R.string.rizum_review_reply_hint, it.name.orEmpty()) }
            ?: getString(R.string.rizum_review_send_title)
        alert(title, text) {
            okButton { send(text, target) }
            cancelButton()
        }
    }

    /**
     * Sends through postReviewUrl or postQuoteUrl. The URL rule gets {{content}}, {{paraIndex}} and {{paraData}};
     * a reply also {{reviewId}} (what is answered), {{parentId}} (its comment), {{isReply}} and {{replyToName}}.
     * A source signals failure by throwing in its script; on success the paragraph's comments load again.
     */
    private fun send(text: String, target: ReviewUiItem?) {
        isSending = true
        val parentId = target?.let { mainItemIndexByKey[it.parentKey] }?.let { detailItems.getOrNull(it)?.id }
        val para = paragraphNum
        val paraData = paragraphData
        Coroutine.async(lifecycleScope, IO) {
            val source = ReadBook.bookSource?.takeIf { it.getKey() == sourceKey } ?: return@async null
            val rule = source.ruleReview?.takeIf { it.enabled } ?: return@async null
            val url = (if (target == null) rule.postReviewUrl else rule.postQuoteUrl)
                ?.takeIf { it.isNotBlank() } ?: return@async null
            val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl } ?: return@async null
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, chapterIndex) ?: return@async null
            AnalyzeUrl(
                url,
                extraParams = mapOf(
                    "content" to text,
                    "reviewId" to target?.id.orEmpty(),
                    "parentId" to parentId.orEmpty(),
                    "isReply" to if (target?.isReply == true) "1" else "0",
                    "replyToName" to target?.name.orEmpty(),
                    "paraIndex" to para.toString(),
                    "paraData" to paraData,
                ),
                baseUrl = chapter.url,
                source = source,
                ruleData = book,
                chapter = chapter,
                coroutineContext = coroutineContext,
            ).sendAwait()
            true
        }.onSuccess(Main) { done ->
            isSending = false
            if (done == null) {
                context?.toastOnUi(R.string.rizum_review_post_missing)
                return@onSuccess
            }
            composer?.setText("")
            stopWriting()
            context?.toastOnUi(R.string.rizum_review_sent)
            if (paragraphNum == para) loadDetailPage(paragraphNum, 1, append = false)
        }.onError {
            isSending = false
            toastFailure(it)
        }
    }

    /** Thrown by [sendAwait] when the site answers with an HTTP error (an expired login: 401, 403...). */
    private class RefusedException(val code: Int) : Exception("HTTP $code")

    /**
     * Rizum: requests a post or like URL; the body is not needed. A data: URL (a script that did the request
     * itself and signals failure by throwing) needs no request. An HTTP error is a failure too.
     */
    private suspend fun AnalyzeUrl.sendAwait() {
        if (urlNoQuery.startsWith("data:")) return
        getResponseAwait().use { if (!it.isSuccessful) throw RefusedException(it.code) }
    }

    private fun toastFailure(e: Throwable) {
        val ctx = context ?: return
        ctx.toastOnUi(
            if (e is RefusedException) ctx.getString(R.string.rizum_review_refused, e.code)
            else e.localizedMessage ?: ctx.getString(R.string.load_over_time)
        )
    }

    /**
     * Rizum: like a comment or reply, or take the like back, through the review rule's voteUpUrl, which upstream
     * declares but never calls. The URL rule gets {{reviewId}}, {{parentId}} (a reply's comment), {{isReply}} and
     * {{undo}} ("1"/"0") besides {{paraIndex}} and {{paraData}}; a source signals failure by throwing in its script.
     */
    private fun like(ui: ReviewUiItem) {
        val reviewId = ui.id?.takeIf { it.isNotBlank() } ?: return
        val parentIndex = mainItemIndexByKey[ui.parentKey] ?: return
        val undo = ui.liked
        val mainId = detailItems.getOrNull(parentIndex)?.id ?: return
        val parentId = if (ui.isReply) mainId else ""
        val para = paragraphNum
        val paraData = paragraphData
        Coroutine.async(lifecycleScope, IO) {
            val source = ReadBook.bookSource?.takeIf { it.getKey() == sourceKey } ?: return@async false
            val url = source.ruleReview?.takeIf { it.enabled }?.voteUpUrl?.takeIf { it.isNotBlank() }
                ?: return@async null
            val book = ReadBook.book?.takeIf { it.bookUrl == bookUrl } ?: return@async false
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, chapterIndex) ?: return@async false
            AnalyzeUrl(
                url,
                extraParams = mapOf(
                    "reviewId" to reviewId,
                    "parentId" to parentId,
                    "isReply" to if (ui.isReply) "1" else "0",
                    "undo" to if (undo) "1" else "0",
                    "paraIndex" to para.toString(),
                    "paraData" to paraData,
                ),
                baseUrl = chapter.url,
                source = source,
                ruleData = book,
                chapter = chapter,
                coroutineContext = coroutineContext,
            ).sendAwait()
            true
        }.onSuccess(Main) { done ->
            if (done == null) context?.toastOnUi(R.string.rizum_review_like_missing)
            if (done != true) return@onSuccess
            // The list may have moved on (another paragraph, a reload) while the like was on its way.
            if (paragraphNum != para) return@onSuccess
            val at = detailItems.indexOfFirst { it.id == mainId }.takeIf { it >= 0 } ?: return@onSuccess
            val main = detailItems[at]
            fun ReviewDetailItem.toggled() =
                copy(liked = !undo, likeCount = ((likeCount ?: 0) + if (undo) -1 else 1).coerceAtLeast(0))
            detailItems[at] = if (!ui.isReply) main.toggled() else main.copy(
                replies = main.replies.map { if (it.id == reviewId) it.toggled() else it }
            )
            renderUiItems()
        }.onError {
            toastFailure(it)
        }
    }

    /** Rizum: the commenter's page from the source (userUrl in the content), opened as a 发现 list. */
    private fun openUser(ui: ReviewUiItem) {
        val url = ui.userUrl?.takeIf { it.isNotBlank() } ?: return
        val source = ReadBook.bookSource?.takeIf { it.getKey() == sourceKey } ?: return
        startActivity<ExploreShowActivity> {
            putExtra("exploreName", ui.name.orEmpty())
            putExtra("sourceUrl", source.bookSourceUrl)
            putExtra("exploreUrl", url)
        }
    }

    private fun openSelectedReplies() {
        val items = adapter.getItems()
        val item = items.firstOrNull { it.selectionKey() == selectedKey } ?: return
        val more = items.firstOrNull { it.itemType == TYPE_MORE && it.parentKey == item.parentKey } ?: return
        if (!more.isLoading) loadReplies(more.parentKey ?: return)
    }

    /** Rizum: shows the page's index-th 段评; the list slides in from the side it comes from. */
    private fun showParagraph(index: Int) {
        val from = pageIds.indexOf(paragraphNum)
        selectedKey = null
        // A reply belongs to a comment of the paragraph left behind; the draft stays, as a 段评 on the new one.
        if (replyTo != null) stopWriting()
        paragraphNum = pageIds[index]
        totalCount = pageCounts[index]
        paragraphData = pageKeys.getOrNull(index).orEmpty()
        quote = pageQuotes.getOrNull(index).orEmpty()
        isLoading = false
        showCount()
        binding.recyclerView.scrollToPosition(0)
        val side = if (index > from) 1 else -1
        binding.recyclerView.translationX = side * binding.recyclerView.width * 0.25f
        binding.recyclerView.alpha = 0f
        binding.recyclerView.animate().translationX(0f).alpha(1f).setDuration(200).start()
        loadDetailPage(paragraphNum, 1, append = false)
    }

    /** Rizum: a swipe across the list steps to the page's previous or next 段评, as ←/→ do. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupSwipe() {
        val detector = GestureDetector(requireContext(), object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val start = e1 ?: return false
                val dx = e2.x - start.x
                if (pageIds.size < 2 || abs(dx) < 48.dpToPx() || abs(dx) < abs(e2.y - start.y) * 1.5f) return false
                val to = pageIds.indexOf(paragraphNum) + if (dx < 0) 1 else -1
                if (to in pageIds.indices) showParagraph(to)
                return true
            }
        })
        binding.recyclerView.addOnItemTouchListener(object :
            androidx.recyclerview.widget.RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(
                rv: androidx.recyclerview.widget.RecyclerView,
                e: MotionEvent
            ): Boolean {
                detector.onTouchEvent(e)
                return false
            }
        })
    }

    private var dotsView: RizumPageDots? = null

    /**
     * Rizum: no total count (upstream showed 「共 N 条评论」); when the page has several 段评, dots for them, the
     * current one a capsule (RizumPageDots).
     */
    private fun showCount() {
        val at = pageIds.indexOf(paragraphNum)
        if (at < 0 || pageIds.size < 2) {
            dotsView?.let { binding.toolBar.removeView(it) }
            dotsView = null
            return
        }
        val dots = dotsView ?: RizumPageDots(requireContext()).also { view ->
            view.setPadding(8.dpToPx(), 0, 8.dpToPx(), 0)
            view.onPick = { i -> if (i != pageIds.indexOf(paragraphNum)) showParagraph(i) }
            binding.toolBar.addView(
                view,
                androidx.appcompat.widget.Toolbar.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.END or Gravity.CENTER_VERTICAL
                ).apply { marginEnd = 10.dpToPx() }
            )
            dotsView = view
        }
        dots.show(pageIds.size, at)
    }

    private fun setupHeightDrag() {
        binding.dragHandle.setOnClickListener {
            val windowHeight = requireContext().windowManager.windowSize.heightPixels
            if (windowHeight <= 0) return@setOnClickListener
            val currentHeight = dialog?.window?.attributes?.height?.takeIf { it > 0 }
                ?: (windowHeight * lastHeightRatio).roundToInt()
            val midpoint = windowHeight * (DEFAULT_HEIGHT_RATIO + MAX_HEIGHT_RATIO) / 2f
            applyDialogHeightRatio(
                if (currentHeight < midpoint) MAX_HEIGHT_RATIO else DEFAULT_HEIGHT_RATIO
            )
        }
        binding.dragHandle.setOnTouchListener { handle, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val windowHeight = requireContext().windowManager.windowSize.heightPixels
                    if (windowHeight <= 0) return@setOnTouchListener false
                    isDraggingHeight = true
                    hasDraggedHeight = false
                    dragStartRawY = event.rawY
                    dragStartHeightPx = dialog?.window?.attributes?.height?.takeIf { it > 0 }
                        ?: (windowHeight * lastHeightRatio).roundToInt()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!isDraggingHeight) return@setOnTouchListener false
                    val deltaY = event.rawY - dragStartRawY
                    if (!hasDraggedHeight && abs(deltaY) < dragTouchSlop) {
                        return@setOnTouchListener true
                    }
                    hasDraggedHeight = true
                    applyDialogHeightPx((dragStartHeightPx - deltaY).roundToInt())
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!isDraggingHeight) return@setOnTouchListener false
                    isDraggingHeight = false
                    if (!hasDraggedHeight) handle.performClick()
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    isDraggingHeight = false
                    true
                }

                else -> false
            }
        }
    }

    private fun applyDialogHeightRatio(heightRatio: Float) {
        val windowHeight = requireContext().windowManager.windowSize.heightPixels
        if (windowHeight <= 0) return
        applyDialogHeightPx((windowHeight * heightRatio).roundToInt())
    }

    private fun applyDialogHeightPx(heightPx: Int) {
        val windowHeight = requireContext().windowManager.windowSize.heightPixels
        if (windowHeight <= 0) return
        val minHeight = (windowHeight * MIN_HEIGHT_RATIO).roundToInt()
        val maxHeight = (windowHeight * MAX_HEIGHT_RATIO).roundToInt()
        val clampedHeight = heightPx.coerceIn(minHeight, maxHeight)
        setLayout(1f, clampedHeight)
        lastHeightRatio = clampedHeight.toFloat() / windowHeight
    }

    override fun onDestroyView() {
        releaseAudioPlayer()
        super.onDestroyView()
    }

    private fun ensureAudioPlayer(): ExoPlayer {
        reviewAudioPlayer?.let { return it }
        return ExoPlayerHelper.createHttpExoPlayer(requireContext()).also { player ->
            player.addListener(audioPlayerListener)
            reviewAudioPlayer = player
        }
    }

    private fun toggleAudioPlayback(audioUrl: String) {
        val source = reviewSource ?: return
        val previousAudioUrl = currentAudioUrl
        val player = ensureAudioPlayer()
        if (currentAudioUrl == audioUrl) {
            if (isAudioPreparing) return
            if (player.isPlaying) {
                player.pause()
            } else {
                player.play()
            }
            refreshAudioPlaybackUi(previousAudioUrl, currentAudioUrl)
            return
        }
        currentAudioUrl = audioUrl
        isAudioPreparing = true
        runCatching {
            val mediaItem = AnalyzeUrl(
                audioUrl,
                source = source
            ).getMediaItem()
            player.setMediaItem(mediaItem, true)
            player.prepare()
            player.playWhenReady = true
        }.onFailure {
            isAudioPreparing = false
            currentAudioUrl = null
            AppLog.put("段评语音播放失败\n${it.localizedMessage}", it)
            context?.toastOnUi(it.localizedMessage ?: getString(R.string.load_over_time))
        }
        refreshAudioPlaybackUi(previousAudioUrl, currentAudioUrl)
    }

    private fun releaseAudioPlayer() {
        val previousAudioUrl = currentAudioUrl
        isAudioPreparing = false
        currentAudioUrl = null
        reviewAudioPlayer?.runCatching {
            removeListener(audioPlayerListener)
            stop()
            clearMediaItems()
            release()
        }
        reviewAudioPlayer = null
        refreshAudioPlaybackUi(previousAudioUrl, currentAudioUrl)
    }

    private fun refreshAudioPlaybackUi(oldAudioUrl: String?, newAudioUrl: String?) {
        if (view == null) return
        val affectedUrls = linkedSetOf<String>()
        oldAudioUrl?.takeIf { it.isNotBlank() }?.let { affectedUrls.add(it) }
        newAudioUrl?.takeIf { it.isNotBlank() }?.let { affectedUrls.add(it) }
        if (affectedUrls.isEmpty()) return
        binding.recyclerView.post {
            if (view == null) return@post
            adapter.getItems().forEachIndexed { index, item ->
                val itemAudioUrl = item.audioUrl
                if (item.itemType == TYPE_NORMAL &&
                    !itemAudioUrl.isNullOrBlank() &&
                    affectedUrls.contains(itemAudioUrl)
                ) {
                    adapter.updateItem(index, PAYLOAD_AUDIO_STATE)
                }
            }
        }
    }

    private fun loadDetailPage(paragraphNum: Int, page: Int, append: Boolean) {
        if (isLoading) return
        if (!append) {
            binding.rotateLoading.visible()
            binding.tvMsg.gone()
            currentPage = 1
            hasMore = true
            nextPageUrl = null
            mainItemIndexByKey.clear()
            detailItems.clear()
            expandedReplyParentKeys.clear()
            replyLoadingParentKeys.clear()
            replyExhaustedParentKeys.clear()
            replyPageByParentKey.clear()
            hasReplyUrl = false
            renderUiItems() // just the quote while the comments load
        }
        if (!hasMore) return
        isLoading = true
        val token = if (append) loadToken else ++loadToken
        Coroutine.async(lifecycleScope, IO, start = CoroutineStart.LAZY) {
            val source = ReadBook.bookSource ?: return@async null
            if (source.getKey() != sourceKey) return@async null
            val book = ReadBook.book ?: return@async null
            if (book.bookUrl != bookUrl) return@async null
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, chapterIndex) ?: return@async null
            if (source.isJsSource()) {
                if (source.mainJs.hashCode() != ruleHash) return@async null
                val result = JsSourceReview.getReviewDetailAwait(
                    source = source,
                    book = book,
                    chapter = chapter,
                    paragraphIndex = paragraphNum,
                    paragraphData = paragraphData,
                    page = page,
                ) ?: return@async null
                return@async ReviewResult(
                    items = result.items,
                    nextPageUrl = result.nextPageUrl,
                    hasNextPageRule = true,
                    hasReplyUrl = JsSourceReview.hasReviewRepliesCapability(source),
                    source = source,
                )
            }
            val rule = source.ruleReview ?: return@async null
            if (!rule.enabled || rule.hashCode() != ruleHash) return@async null
            val firstPageUrlRule = rule.reviewDetailUrl?.takeIf { it.isNotBlank() } ?: return@async null
            val nextPageUrlRule = rule.reviewDetailNextPageUrl?.takeIf { it.isNotBlank() }
            val effectiveNextUrl = nextPageUrl?.takeIf { it.isNotBlank() }
            if (page > 1 && effectiveNextUrl == null && nextPageUrlRule == null) return@async null
            val detailUrlRule = when {
                page > 1 && !effectiveNextUrl.isNullOrBlank() -> effectiveNextUrl
                page > 1 -> nextPageUrlRule ?: firstPageUrlRule
                else -> firstPageUrlRule
            }
            if (rule.detailListRule.isNullOrBlank() || rule.detailContentRule.isNullOrBlank()) {
                return@async null
            }
            val paraIndex = paragraphNum.toString()
            val paraData = paragraphData
            val analyzeUrl = AnalyzeUrl(
                detailUrlRule,
                page = page,
                extraParams = mapOf(
                    "paraIndex" to paraIndex,
                    "paraData" to paraData,
                    "page" to page.toString()
                ),
                baseUrl = chapter.url,
                source = source,
                ruleData = book,
                chapter = chapter,
                coroutineContext = coroutineContext
            )
            val response = analyzeUrl.getStrResponseAwait(useWebView = false)
            // Rizum: a failed request said 文章内容为空 (晋江's CDN answers 522 with an empty body while its server is
            // down). Say it failed, so closing and opening again is the obvious next step.
            if (!response.isSuccessful()) error("段评没有加载出来（HTTP ${response.code()}），关掉再打开试试")
            val body = response.body ?: ""
            val result = ReviewRuleParser.parseDetailPage(
                body = body,
                rule = rule,
                nextPageRule = nextPageUrlRule,
                baseUrl = analyzeUrl.url,
                source = source,
                book = book,
                chapter = chapter,
                context = coroutineContext,
                paraIndex = paraIndex,
                paraData = paraData,
                page = page.toString()
            )
            ReviewResult(
                items = result.items,
                nextPageUrl = result.nextPageUrl,
                hasNextPageRule = nextPageUrlRule != null,
                hasReplyUrl = !rule.reviewQuoteUrl.isNullOrBlank() &&
                        !rule.replyListRule.isNullOrBlank() &&
                        !rule.replyContentRule.isNullOrBlank(),
                source = source,
            )
        }.onSuccess(Main) { result ->
            if (token != loadToken) return@onSuccess
            if (!append) {
                binding.rotateLoading.gone()
            }
            result?.source?.let { reviewSource = it }
            result?.let { hasReplyUrl = it.hasReplyUrl }
            val items = result?.items.orEmpty()
            val nextUrlFromRule = result?.nextPageUrl
            if (result?.hasNextPageRule == true) {
                nextPageUrl = nextUrlFromRule
                if (nextUrlFromRule.isNullOrBlank()) {
                    hasMore = false
                }
            }
            if (items.isEmpty() && !append) {
                hasMore = false
                binding.tvMsg.text = getString(R.string.content_empty)
                binding.tvMsg.visible()
                isLoading = false
                return@onSuccess
            }
            if (items.isEmpty()) {
                hasMore = false
                isLoading = false
                return@onSuccess
            }
            val mergedCount = mergeDetailItems(items)
            if (mergedCount == 0 && append) {
                hasMore = false
                isLoading = false
                return@onSuccess
            }
            currentPage = page
            renderUiItems()
            isLoading = false
        }.onError {
            if (token != loadToken) return@onError
            isLoading = false
            if (!append) {
                binding.rotateLoading.gone()
                binding.tvMsg.text = it.localizedMessage ?: getString(R.string.content_empty)
                binding.tvMsg.visible()
            }
        }.start()
    }

    private fun loadReplies(parentKey: String) {
        if (!hasReplyUrl || !replyLoadingParentKeys.add(parentKey)) return
        val itemIndex = mainItemIndexByKey[parentKey]
        val reviewId = itemIndex?.let { detailItems.getOrNull(it)?.id }
            ?.takeIf { it.isNotBlank() }
        if (reviewId == null) {
            replyLoadingParentKeys.remove(parentKey)
            return
        }
        val page = (replyPageByParentKey[parentKey] ?: 0) + 1
        renderUiItems()
        Coroutine.async(lifecycleScope, IO, start = CoroutineStart.LAZY) {
            val source = ReadBook.bookSource ?: return@async null
            if (source.getKey() != sourceKey) return@async null
            val book = ReadBook.book ?: return@async null
            if (book.bookUrl != bookUrl) return@async null
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, chapterIndex)
                ?: return@async null
            if (source.isJsSource()) {
                if (source.mainJs.hashCode() != ruleHash) return@async null
                val replies = JsSourceReview.getReviewRepliesAwait(
                    source = source,
                    book = book,
                    chapter = chapter,
                    paragraphIndex = paragraphNum,
                    paragraphData = paragraphData,
                    reviewId = reviewId,
                    page = page,
                ) ?: return@async null
                return@async ReplyResult(
                    replies = replies,
                    page = page,
                    source = source,
                )
            }
            val rule = source.ruleReview ?: return@async null
            if (!rule.enabled || rule.hashCode() != ruleHash) return@async null
            val replyUrlRule = rule.reviewQuoteUrl?.takeIf { it.isNotBlank() }
                ?: return@async null
            if (rule.replyListRule.isNullOrBlank() || rule.replyContentRule.isNullOrBlank()) {
                return@async null
            }
            val paraIndex = paragraphNum.toString()
            val analyzeUrl = AnalyzeUrl(
                replyUrlRule,
                page = page,
                extraParams = mapOf(
                    "paraIndex" to paraIndex,
                    "paraData" to paragraphData,
                    "reviewId" to reviewId,
                    "page" to page.toString(),
                ),
                baseUrl = chapter.url,
                source = source,
                ruleData = book,
                chapter = chapter,
                coroutineContext = coroutineContext,
            )
            val body = analyzeUrl.getStrResponseAwait(useWebView = false).body
                ?.takeIf { it.isNotBlank() }
                ?: error(getString(R.string.content_empty))
            ReplyResult(
                replies = ReviewRuleParser.parseReplyPage(
                    body = body,
                    rule = rule,
                    baseUrl = analyzeUrl.url,
                    source = source,
                    book = book,
                    chapter = chapter,
                    context = coroutineContext,
                    paraIndex = paraIndex,
                    paraData = paragraphData,
                    page = page.toString(),
                ),
                page = page,
                source = source,
            )
        }.onSuccess(Main) { result ->
            replyLoadingParentKeys.remove(parentKey)
            if (result == null) {
                context?.toastOnUi(R.string.review_rule_missing)
                renderUiItems()
                return@onSuccess
            }
            reviewSource = result.source
            val currentIndex = mainItemIndexByKey[parentKey]
            val current = currentIndex?.let { detailItems.getOrNull(it) }
            if (current == null) {
                renderUiItems()
                return@onSuccess
            }
            replyPageByParentKey[parentKey] = result.page
            expandedReplyParentKeys.add(parentKey)
            if (result.replies.isEmpty()) {
                replyExhaustedParentKeys.add(parentKey)
            } else {
                val replies = mergeReplies(current.replies, result.replies)
                detailItems[currentIndex] = current.copy(replies = replies)
                if (replies.size == current.replies.size ||
                    current.replyCount != null && replies.size >= current.replyCount
                ) {
                    replyExhaustedParentKeys.add(parentKey)
                }
            }
            renderUiItems()
        }.onError {
            replyLoadingParentKeys.remove(parentKey)
            context?.toastOnUi(it.localizedMessage ?: getString(R.string.load_over_time))
            renderUiItems()
        }.start()
    }

    private fun buildDetailItemKey(item: ReviewDetailItem, isReply: Boolean): String {
        val id = item.id?.trim().orEmpty()
        if (id.isNotEmpty()) {
            return (if (isReply) "r|" else "m|") + id
        }
        return buildString {
            append(if (isReply) "r" else "m")
            append('|')
            append(item.name.orEmpty())
            append('|')
            append(item.replyToName.orEmpty())
            append('|')
            append(item.content.orEmpty())
            append('|')
            append(item.time.orEmpty())
            append('|')
            append(item.avatar.orEmpty())
            append('|')
            append(item.imageUrl.orEmpty())
            append('|')
            append(item.audioUrl.orEmpty())
        }
    }

    private fun mergeDetailItems(newItems: List<ReviewDetailItem>): Int {
        var changed = 0
        newItems.forEach { incoming ->
            val mainKey = buildDetailItemKey(incoming, isReply = false)
            val normalizedReplies = dedupeReplies(incoming.replies)
            val normalized = incoming.copy(replies = normalizedReplies)
            val index = mainItemIndexByKey[mainKey]
            if (index == null) {
                detailItems.add(normalized)
                mainItemIndexByKey[mainKey] = detailItems.lastIndex
                changed++
            } else {
                val old = detailItems[index]
                val mergedReplies = mergeReplies(old.replies, normalized.replies)
                val mergedReplyCount = max(old.replyCount ?: 0, normalized.replyCount ?: 0)
                    .takeIf { it > 0 }
                if (mergedReplies.size != old.replies.size || mergedReplyCount != old.replyCount) {
                    detailItems[index] = old.copy(
                        replies = mergedReplies,
                        replyCount = mergedReplyCount
                    )
                    changed++
                }
            }
        }
        return changed
    }

    private fun dedupeReplies(replies: List<ReviewDetailItem>): List<ReviewDetailItem> {
        if (replies.isEmpty()) return replies
        val seen = HashSet<String>(replies.size)
        val result = ArrayList<ReviewDetailItem>(replies.size)
        replies.forEach { reply ->
            val key = buildDetailItemKey(reply, isReply = true)
            if (seen.add(key)) result.add(reply)
        }
        return result
    }

    private fun mergeReplies(
        oldReplies: List<ReviewDetailItem>,
        newReplies: List<ReviewDetailItem>
    ): List<ReviewDetailItem> {
        if (oldReplies.isEmpty()) return newReplies
        if (newReplies.isEmpty()) return oldReplies
        val result = ArrayList<ReviewDetailItem>(oldReplies.size + newReplies.size)
        result.addAll(oldReplies)
        val seen = HashSet<String>(oldReplies.size + newReplies.size)
        oldReplies.forEach { seen.add(buildDetailItemKey(it, isReply = true)) }
        newReplies.forEach { reply ->
            val key = buildDetailItemKey(reply, isReply = true)
            if (seen.add(key)) result.add(reply)
        }
        return result
    }

    private data class ReviewResult(
        val items: List<ReviewDetailItem>,
        val nextPageUrl: String?,
        val hasNextPageRule: Boolean,
        val hasReplyUrl: Boolean,
        val source: BaseSource,
    )

    private data class ReplyResult(
        val replies: List<ReviewDetailItem>,
        val page: Int,
        val source: BaseSource,
    )

    private data class ReviewUiItem(
        val id: String?,
        val avatar: String?,
        val name: String?,
        val replyToName: String?,
        val badges: List<String>,
        val content: String?,
        val imageUrl: String?,
        val audioUrl: String?,
        val time: String?,
        val likeCount: Int?,
        val isReply: Boolean,
        val itemType: Int = TYPE_NORMAL,
        val parentKey: String? = null,
        val moreCount: Int = 0,
        val isLoading: Boolean = false,
        // Rizum: a reply's floor (1楼, 2楼…), a divider above a comment that follows another, thin lines between the
        // rows of a reply block, and the block's last row.
        val floor: Int = 0,
        val dividerTop: Boolean = false,
        val dividerBottom: Boolean = false,
        val blockStart: Boolean = false,
        val blockEnd: Boolean = false,
        val userUrl: String? = null,
        val liked: Boolean = false,
        val richText: String? = null,
    )

    private fun flattenItems(items: List<ReviewDetailItem>): List<ReviewUiItem> {
        val list = ArrayList<ReviewUiItem>()
        quote.takeIf { it.isNotBlank() }?.let { list.add(quoteItem(it)) }
        items.forEachIndexed { index, item ->
            val parentKey = buildDetailItemKey(item, isReply = false)
            list.add(item.toUiItem(isReply = false, parentKey = parentKey).copy(dividerTop = index > 0))

            val loadedReplyCount = item.replies.size
            val totalReplyCount = max(item.replyCount ?: 0, loadedReplyCount)
            val isExpanded = loadedReplyCount > 0 ||
                    expandedReplyParentKeys.contains(parentKey)
            val canLoadMore = hasReplyUrl &&
                    !item.id.isNullOrBlank() &&
                    !replyExhaustedParentKeys.contains(parentKey) &&
                    (item.replyCount ?: 0) > loadedReplyCount

            val block = ArrayList<ReviewUiItem>()
            if (isExpanded) {
                item.replies.forEachIndexed { i, reply ->
                    block.add(reply.toUiItem(isReply = true, parentKey = parentKey).copy(floor = i + 1))
                }
            }

            if (!((!isExpanded && loadedReplyCount <= 0 && !canLoadMore) ||
                (isExpanded && !canLoadMore))
            ) {
                val moreCount = if (isExpanded) {
                    totalReplyCount - loadedReplyCount
                } else {
                    totalReplyCount
                }
                block.add(moreItem(parentKey, moreCount))
            }
            block.forEachIndexed { i, row ->
                list.add(
                    row.copy(dividerBottom = i < block.lastIndex, blockStart = i == 0, blockEnd = i == block.lastIndex)
                )
            }
        }
        return list
    }

    private fun quoteItem(text: String) = ReviewUiItem(
        id = null, avatar = null, name = null, replyToName = null, badges = emptyList(), content = text,
        imageUrl = null, audioUrl = null, time = null, likeCount = null, isReply = false, itemType = TYPE_QUOTE,
    )

    private fun moreItem(parentKey: String, moreCount: Int) =
                ReviewUiItem(
                    id = null,
                    avatar = null,
                    name = null,
                    replyToName = null,
                    badges = emptyList(),
                    content = null,
                    imageUrl = null,
                    audioUrl = null,
                    time = null,
                    likeCount = null,
                    isReply = false,
                    itemType = TYPE_MORE,
                    parentKey = parentKey,
                    moreCount = moreCount,
                    isLoading = replyLoadingParentKeys.contains(parentKey),
                )

    private fun renderUiItems() {
        val uiItems = flattenItems(detailItems)
        adapter.setItems(uiItems, uiItemDiffCallback, skipDiff = true)
    }

    private fun ReviewDetailItem.toUiItem(isReply: Boolean, parentKey: String? = null) = ReviewUiItem(
        id = id,
        avatar = avatar,
        name = name,
        replyToName = replyToName,
        badges = badges,
        content = content,
        imageUrl = imageUrl,
        audioUrl = audioUrl,
        time = time,
        likeCount = likeCount,
        isReply = isReply,
        parentKey = parentKey,
        userUrl = userUrl,
        liked = liked == true,
        richText = richText,
    )

    /** Rizum: a sticker in a line of text: the image once loaded, its alt text before. */
    private class StickerDrawable(size: Int, val alt: String, val paint: Paint) : Drawable() {
        var image: Drawable? = null

        init {
            setBounds(0, 0, size, size)
        }

        override fun draw(canvas: Canvas) {
            val img = image
            if (img != null) {
                img.bounds = bounds
                img.draw(canvas)
            } else if (alt.isNotEmpty()) {
                canvas.drawText(alt, 0f, bounds.bottom - paint.descent(), paint)
            }
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /**
     * Rizum: fetches the source's stickers (the review rule's stickerUrls: a JSON array or one URL per line, or a
     * script giving one) into the image cache, once per source and run of the app.
     */
    private fun preloadStickers() {
        if (!preloadedStickerSources.add(sourceKey)) return
        Coroutine.async(lifecycleScope, IO) {
            val source = ReadBook.bookSource?.takeIf { it.getKey() == sourceKey } ?: return@async emptyList()
            val rule = source.ruleReview?.stickerUrls?.trim()?.takeIf { it.isNotEmpty() } ?: return@async emptyList()
            val value = when {
                rule.startsWith("@js:", true) -> source.evalJS(rule.substring(4)).toString()
                rule.startsWith("<js>", true) -> source.evalJS(rule.substring(4).substringBeforeLast("</js>")).toString()
                else -> rule
            }
            GSON.fromJsonArray<String>(value).getOrNull()
                ?: value.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        }.onSuccess(Main) { urls ->
            val ctx = context ?: return@onSuccess
            urls.forEach {
                ImageLoader.load(ctx.applicationContext, it).apply(sourceImageOptions).priority(Priority.LOW).preload()
            }
        }
    }

    private companion object {
        private val preloadedStickerSources = HashSet<String>()
        private val imgTag = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
        private val srcAttr = Regex("\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        private val altAttr = Regex("\\b(?:alt|title)\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
        private const val DEFAULT_HEIGHT_RATIO = 0.68f
        private const val MIN_HEIGHT_RATIO = 0.35f
        private const val MAX_HEIGHT_RATIO = 0.92f
        const val ARG_PARAGRAPH_NUM = "paragraphNum"
        const val ARG_TOTAL_COUNT = "totalCount"
        const val ARG_CHAPTER_INDEX = "chapterIndex"
        const val ARG_PARAGRAPH_DATA = "paragraphData"
        const val ARG_BOOK_URL = "bookUrl"
        const val ARG_SOURCE_KEY = "sourceKey"
        const val ARG_RULE_HASH = "ruleHash"
        const val ARG_PAGE_IDS = "rizumPageIds"
        const val ARG_PAGE_COUNTS = "rizumPageCounts"
        const val ARG_PAGE_KEYS = "rizumPageKeys"
        const val TYPE_NORMAL = 0
        const val TYPE_MORE = 1
        const val TYPE_QUOTE = 2
        const val ARG_QUOTE = "rizumQuote"
        const val ARG_PAGE_QUOTES = "rizumPageQuotes"
        const val PAYLOAD_AUDIO_STATE = "review_audio_state"
        private const val NARROW_HEIGHT_RATIO = 0.86f
    }

    private inner class ReviewAdapter(context: Context) :
        RecyclerAdapter<ReviewUiItem, ItemReviewCommentBinding>(context) {

        private val imageSizes = HashMap<String, Size>()

        override fun getViewBinding(parent: ViewGroup): ItemReviewCommentBinding {
            return ItemReviewCommentBinding.inflate(inflater, parent, false)
        }

        override fun convert(
            holder: ItemViewHolder,
            binding: ItemReviewCommentBinding,
            item: ReviewUiItem,
            payloads: MutableList<Any>
        ) {
            if (payloads.any { it == PAYLOAD_AUDIO_STATE }) {
                bindAudioState(binding, item)
                return
            }
            // Rizum: header row, text from the left edge, footer row; replies and the "more" row in a tinted block
            // inset from the sides, the paragraph quote in a lighter one.
            val res = context.resources
            val gap = res.getDimensionPixelSize(R.dimen.rizum_review_gap)
            val inset = res.getDimensionPixelSize(R.dimen.rizum_review_reply_inset)
            val inBlock = item.isReply || item.itemType == TYPE_MORE
            (binding.root.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                val side = if (inBlock || item.itemType == TYPE_QUOTE) inset else 0
                lp.marginStart = side
                lp.marginEnd = side
                lp.topMargin = if (item.itemType == TYPE_QUOTE) gap else 0
                lp.bottomMargin = if (item.blockEnd || item.itemType == TYPE_QUOTE) gap else 0
                binding.root.layoutParams = lp
            }
            binding.root.background = when {
                item.itemType == TYPE_QUOTE ->
                    roundedTint(R.color.rizum_review_quote_bg, top = true, bottom = true)
                inBlock -> roundedTint(R.color.rizum_review_reply_bg, item.blockStart, item.blockEnd)
                else -> null
            }
            binding.root.isEnabled = !item.isLoading
            binding.root.foreground = if (item.selectionKey() == selectedKey) selectionDrawable else null
            binding.vDividerTop.visibility = if (item.dividerTop) View.VISIBLE else View.GONE
            binding.vDivider.visibility = if (item.dividerBottom) View.VISIBLE else View.GONE
            binding.tvContent.maxLines = Int.MAX_VALUE
            binding.tvContent.setPadding(0, 0, 0, 0)
            val tvContentLp = binding.tvContent.layoutParams as ViewGroup.MarginLayoutParams

            if (item.itemType == TYPE_MORE || item.itemType == TYPE_QUOTE) {
                binding.llHeader.gone()
                binding.llFooter.gone()
                binding.ivMedia.gone()
                binding.tvAudio.gone()
                binding.tvContent.visible()
                binding.tvContent.textSize = 14f
                binding.tvContent.setPadding(0, gap, 0, gap)
                tvContentLp.topMargin = 0
                binding.tvContent.layoutParams = tvContentLp
                if (item.itemType == TYPE_QUOTE) {
                    binding.tvContent.setTextColor(context.getCompatColor(R.color.secondaryText))
                    binding.tvContent.maxLines = 2
                    binding.tvContent.ellipsize = android.text.TextUtils.TruncateAt.END
                    val label = getString(R.string.rizum_review_quote)
                    binding.tvContent.text = SpannableStringBuilder(label).apply {
                        setSpan(
                            ForegroundColorSpan(context.accentColor),
                            0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        append(item.content.orEmpty())
                    }
                } else {
                    binding.tvContent.setTextColor(context.accentColor)
                    binding.tvContent.text = if (item.isLoading) {
                        context.getString(R.string.loading)
                    } else {
                        context.getString(R.string.review_more_replies, item.moreCount)
                    }
                }
                return
            }
            binding.tvContent.ellipsize = null
            binding.llHeader.visible()
            binding.llFooter.visible()

            if (item.avatar.isNullOrBlank()) {
                binding.ivAvatar.gone()
            } else {
                binding.ivAvatar.visible()
                ImageLoader.load(context, item.avatar)
                    .apply(sourceImageOptions)
                    .circleCrop()
                    .into(binding.ivAvatar)
            }

            val secondaryColor = context.getCompatColor(R.color.secondaryText)
            val contentColor = context.getCompatColor(R.color.reviewContentText)
            binding.llBadges.visibility = if (item.badges.isEmpty()) View.GONE else View.VISIBLE
            bindBadges(binding.llBadges, item.badges)
            binding.tvName.text = item.name.orEmpty()
            binding.tvName.visibility = if (item.name.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.tvFloor.text = if (item.floor > 0) getString(R.string.rizum_review_floor, item.floor) else ""
            binding.tvFloor.visibility = if (item.floor > 0) View.VISIBLE else View.GONE
            if (item.isReply) {
                val content: CharSequence = item.richText?.let { stickerText(binding.tvContent, it.trim()) }
                    ?: item.content.orEmpty().trim()
                val replyToName = item.replyToName.orEmpty().trim()
                binding.tvContent.text = when {
                    content.isEmpty() || replyToName.isEmpty() -> content
                    else -> SpannableStringBuilder().apply {
                        val prefix = "回复 $replyToName："
                        append(prefix)
                        setSpan(
                            ForegroundColorSpan(secondaryColor),
                            0,
                            prefix.length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        append(content)
                    }
                }
            } else {
                binding.tvContent.text = item.richText?.let { stickerText(binding.tvContent, it) }
                    ?: item.content.orEmpty()
            }
            val hasText = binding.tvContent.text?.isNotBlank() == true
            binding.tvContent.visibility = if (hasText) View.VISIBLE else View.GONE
            if (item.isReply) {
                binding.tvContent.textSize = 14f
            } else {
                binding.tvContent.setTextSize(
                    android.util.TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.rizum_review_text)
                )
            }
            binding.tvContent.setTextColor(contentColor)
            tvContentLp.topMargin = 4.dpToPx()
            binding.tvContent.layoutParams = tvContentLp

            bindReviewImage(binding, item.imageUrl)

            bindAudioState(binding, item)

            binding.tvTime.text = item.time.orEmpty()
            // Rizum: replies can be liked too; a liked item shows the filled thumb in the accent colour.
            val likeColor = if (item.liked) context.accentColor else secondaryColor
            binding.ivLike.setImageResource(if (item.liked) R.drawable.ic_rizum_like_filled else R.drawable.ic_rizum_like_outline)
            binding.ivLike.imageTintList = ColorStateList.valueOf(likeColor)
            binding.tvLikeCount.setTextColor(likeColor)
            val likeCount = item.likeCount
            binding.ivLike.visible()
            binding.llLikeArea.visible()
            if (likeCount != null && likeCount > 0) {
                binding.tvLikeCount.text = likeCount.toString()
                binding.tvLikeCount.visible()
            } else {
                binding.tvLikeCount.gone()
            }
            // Rizum: a reply button, as in 晋江's app, when the source can post replies.
            binding.ivReply.visibility = if (canReply) View.VISIBLE else View.GONE
            binding.ivReply.imageTintList = ColorStateList.valueOf(secondaryColor)

        }

        /**
         * Rizum: a comment's richText, with each <img src alt> drawn in the line at about the text's height (loaded
         * through the image cache, so preloaded stickers show at once) and its alt shown until it has loaded.
         */
        private fun stickerText(tv: TextView, html: String): CharSequence {
            val text = SpannableStringBuilder()
            val size = (tv.textSize * 1.5f).roundToInt()
            var last = 0
            imgTag.findAll(html).forEach { tag ->
                text.append(html, last, tag.range.first)
                last = tag.range.last + 1
                val src = srcAttr.find(tag.value)?.groupValues?.get(1) ?: return@forEach
                val alt = altAttr.find(tag.value)?.groupValues?.get(1).orEmpty()
                val sticker = StickerDrawable(size, alt, tv.paint)
                val start = text.length
                text.append(alt.ifEmpty { "￼" })
                text.setSpan(ImageSpan(sticker, DynamicDrawableSpan.ALIGN_BOTTOM), start, text.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                // Ahead of the background preload of the whole set, which would otherwise hold these up.
                ImageLoader.load(tv.context, src).apply(sourceImageOptions).priority(Priority.IMMEDIATE)
                    .into(object : CustomTarget<Drawable>(size, size) {
                        override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                            sticker.image = resource
                            tv.invalidate()
                        }

                        override fun onLoadCleared(placeholder: Drawable?) = Unit
                    })
            }
            text.append(html, last, html.length)
            return text
        }

        /** A tint with rounded corners at the top and/or bottom: the quote, and each end of a reply block. */
        private fun roundedTint(colorRes: Int, top: Boolean, bottom: Boolean) = GradientDrawable().apply {
            setColor(context.getCompatColor(colorRes))
            val r = 8.dpToPx().toFloat()
            val t = if (top) r else 0f
            val b = if (bottom) r else 0f
            cornerRadii = floatArrayOf(t, t, t, t, b, b, b, b)
        }

        private fun bindReviewImage(binding: ItemReviewCommentBinding, imageUrl: String?) {
            val imageView = binding.ivMedia
            Glide.with(context).clear(imageView)
            imageView.setImageDrawable(null)
            imageView.updateLayoutParams<ViewGroup.LayoutParams> {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            if (imageUrl.isNullOrBlank()) {
                imageView.gone()
                return
            }

            val imageRequest = ImageLoader.load(context, imageUrl)
                .apply(sourceImageOptions)
                .addListener(object : RequestListener<Drawable> {
                    override fun onLoadFailed(
                        e: GlideException?,
                        model: Any?,
                        target: Target<Drawable>,
                        isFirstResource: Boolean
                    ): Boolean = false

                    override fun onResourceReady(
                        resource: Drawable,
                        model: Any,
                        target: Target<Drawable>?,
                        dataSource: DataSource,
                        isFirstResource: Boolean
                    ): Boolean {
                        val width = resource.intrinsicWidth
                        val height = resource.intrinsicHeight
                        if (width > 0 && height > 0) {
                            imageSizes[imageUrl] = Size(width, height)
                        }
                        return false
                    }
                })
            imageSizes[imageUrl]?.let { size ->
                val placeholder = ShapeDrawable().apply {
                    intrinsicWidth = size.width
                    intrinsicHeight = size.height
                    paint.color = Color.TRANSPARENT
                }
                imageRequest.placeholder(placeholder).error(placeholder)
            }
            imageView.visible()
            imageRequest.into(imageView)
        }

        override fun registerListener(holder: ItemViewHolder, binding: ItemReviewCommentBinding) {
            // Rizum: the window draws its own selection; Android's default focus highlight would grey whichever row
            // takes key focus when the window opens (the quote, at the top).
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                binding.root.defaultFocusHighlightEnabled = false
            }
            binding.root.setOnClickListener {
                val item = getItemByLayoutPosition(holder.layoutPosition) ?: return@setOnClickListener
                if (item.itemType == TYPE_MORE) {
                    if (item.isLoading) return@setOnClickListener
                    val parentKey = item.parentKey ?: return@setOnClickListener
                    loadReplies(parentKey)
                }
            }
            binding.ivReply.setOnClickListener {
                getItemByLayoutPosition(holder.layoutPosition)?.takeIf { it.itemType == TYPE_NORMAL }
                    ?.let { startWriting(it) }
            }
            binding.llLikeArea.setOnClickListener {
                val item = getItemByLayoutPosition(holder.layoutPosition) ?: return@setOnClickListener
                if (item.itemType == TYPE_NORMAL) like(item)
            }
            binding.tvName.setOnClickListener {
                getItemByLayoutPosition(holder.layoutPosition)?.let { openUser(it) }
            }
            binding.ivMedia.setOnClickListener {
                val item = getItemByLayoutPosition(holder.layoutPosition) ?: return@setOnClickListener
                val imageUrl = item.imageUrl ?: return@setOnClickListener
                PhotoDialog(imageUrl, sourceKey)
                    .show(this@ReviewDetailDialog.childFragmentManager, "reviewPhoto")
            }
            binding.tvAudio.setOnClickListener {
                val item = getItemByLayoutPosition(holder.layoutPosition) ?: return@setOnClickListener
                val audioUrl = item.audioUrl ?: return@setOnClickListener
                toggleAudioPlayback(audioUrl)
            }
        }

        private fun bindAudioState(binding: ItemReviewCommentBinding, item: ReviewUiItem) {
            if (item.itemType == TYPE_MORE || item.audioUrl.isNullOrBlank()) {
                binding.tvAudio.gone()
                return
            }
            val isCurrentAudio = item.audioUrl == currentAudioUrl
            val audioTextRes = when {
                isCurrentAudio && isAudioPreparing -> R.string.loading
                isCurrentAudio && reviewAudioPlayer?.isPlaying == true -> R.string.review_pause_audio
                else -> R.string.review_play_audio
            }
            val audioIconRes = if (isCurrentAudio && reviewAudioPlayer?.isPlaying == true) {
                R.drawable.ic_pause_24dp
            } else {
                R.drawable.ic_play_24dp
            }
            binding.tvAudio.visible()
            binding.tvAudio.text = context.getString(audioTextRes)
            binding.tvAudio.setCompoundDrawablesRelativeWithIntrinsicBounds(
                audioIconRes,
                0,
                0,
                0
            )
        }

        private fun bindBadges(container: FlexboxLayout, badges: List<String>) {
            container.removeAllViews()
            if (badges.isEmpty()) {
                container.gone()
                return
            }
            container.visible()
            badges.forEach { badge ->
                if (badge.isAbsUrl() || badge.isDataUrl()) {
                    val badgeHeight = 20.dpToPx()
                    val iv = ImageView(context).apply {
                        layoutParams = FlexboxLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            badgeHeight
                        ).apply { setMargins(0, 0, 6.dpToPx(), 0) }
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        adjustViewBounds = true
                    }
                    ImageLoader.load(context, badge)
                        .apply(sourceImageOptions)
                        .into(iv)
                    container.addView(iv)
                } else {
                    val tv = TextView(context).apply {
                        layoutParams = FlexboxLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(0, 0, 6.dpToPx(), 0) }
                        setPadding(6.dpToPx(), 2.dpToPx(), 6.dpToPx(), 2.dpToPx())
                        setTextColor(context.getCompatColor(R.color.secondaryText))
                        textSize = 11f
                        text = badge
                        setBackgroundResource(R.drawable.bg_review_badge_chip)
                    }
                    container.addView(tv)
                }
            }
        }
    }
}
