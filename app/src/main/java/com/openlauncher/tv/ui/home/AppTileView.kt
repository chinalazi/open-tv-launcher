package com.openlauncher.tv.ui.home

import android.content.Context
import com.openlauncher.tv.R
import android.graphics.Rect
import android.graphics.Typeface
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.openlauncher.tv.data.local.AppItemEntity

/** 首页与全部应用共用的云湾玻璃卡片。 */
class AppTileView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    /** 图标容器边长（dp），0 使用默认尺寸。 */
    sizeDp: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val iconBox = FrameLayout(context)
    private val iconView = ImageView(context)
    private val monogram = TextView(context)
    private val labelView = TextView(context)

    /** 聚焦回调，交给 RecyclerView 适配器转发给桌面。 */
    var focusChanged: ((Boolean) -> Unit)? = null

    private val tileSize = if (sizeDp > 0) sizeDp else 64

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        isFocusable = true
        isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        clipChildren = false
        clipToPadding = false
        setBackgroundResource(R.drawable.yunwan_card)
        setPadding(dp(8), dp(10), dp(8), dp(10))

        iconView.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xEEFFFFFF.toInt())
            cornerRadius = dp(12).toFloat()
        }
        iconView.clipToOutline = true
        iconView.scaleType = ImageView.ScaleType.FIT_CENTER
        val tilePx = dp(tileSize)
        val iconPx = dp((tileSize * 0.76f).toInt())
        iconBox.addView(
            iconView,
            FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER)
        )
        monogram.apply {
            gravity = Gravity.CENTER
            textSize = 22f
            setTextColor(0xFF074FD3.toInt())
            visibility = GONE
        }
        iconBox.addView(monogram, FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER))
        addView(iconBox, LinearLayout.LayoutParams(tilePx, tilePx))

        labelView.apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(0xFF102D50.toInt())
            textSize = 18f
            includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            letterSpacing = 0.02f
        }
        addView(
            labelView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            val inner = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
            val side = minOf(dp(tileSize), inner)
            iconBox.layoutParams.apply { width = side; height = side }
            iconView.layoutParams.apply { width = (side * 0.76f).toInt(); height = width }
            val labelWidth = labelView.paint.measureText(labelView.text.toString())
            labelView.textScaleX = if (labelWidth > 0) {
                ((inner - 2) * labelView.textScaleX / labelWidth).coerceIn(0.8f, 1f)
            } else 1f
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private var boundApp: AppItemEntity? = null
    private var iconJob: Job? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        loadIcon()
    }

    override fun onDetachedFromWindow() {
        iconJob?.cancel()
        iconJob = null
        super.onDetachedFromWindow()
    }

    private fun loadIcon() {
        iconJob?.cancel()
        val item = boundApp ?: return
        val owner = findViewTreeLifecycleOwner() ?: return
        iconJob = owner.lifecycleScope.launch {
            AppIconCache.changes.collectLatest { version ->
                val icon = AppIconCache.load(context.applicationContext, item.packageName, version)
                if (boundApp === item && version == AppIconCache.changes.value) {
                    iconView.setImageDrawable(icon)
                    monogram.visibility = if (icon == null) VISIBLE else GONE
                }
            }
        }
    }

    fun bindApp(item: AppItemEntity) {
        labelView.text = item.label
        boundApp = item
        iconView.setImageDrawable(null)
        val name = item.label.trim().ifEmpty { "?" }
        monogram.text = name.substring(0, name.offsetByCodePoints(0, 1))
        monogram.visibility = VISIBLE
        if (isAttachedToWindow) loadIcon()
        iconView.clearColorFilter()
        contentDescription = item.label
    }

    fun bindAction(@DrawableRes iconRes: Int, title: String, iconTint: Int? = null) {
        iconJob?.cancel()
        boundApp = null
        monogram.visibility = GONE
        labelView.text = title
        iconView.setImageResource(iconRes)
        if (iconTint == null) iconView.clearColorFilter() else iconView.setColorFilter(iconTint)
        contentDescription = title
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        animate().cancel()
        animate()
            .scaleX(if (gainFocus) 1.05f else 1f)
            .scaleY(if (gainFocus) 1.05f else 1f)
            .setDuration(210L)
            .setInterpolator(focusCurve)
            .start()

        focusChanged?.invoke(gainFocus)
    }

    fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private val focusCurve = android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f)
    }
}
