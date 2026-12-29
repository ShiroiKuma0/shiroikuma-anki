// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.browser.search

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.google.android.material.color.MaterialColors
import kotlin.math.max
import com.ichi2.anki.common.android.R as CommonR

/**
 * A thin bar with one rounded segment per card state, each as wide as its share of the search.
 * Tapping a segment chooses that state; tapping the chosen one goes back to “All”.
 * Hidden when there are no cards.
 */
class CardStateShareBar
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0,
    ) : View(context, attrs, defStyleAttr) {
        private class Segment(
            val state: CardState,
            val count: Int,
            val colour: Int,
        )

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val density = resources.displayMetrics.density
        private val barHeight = 8 * density
        private val chosenHeight = 12 * density
        private val gap = 4 * density
        private val minWidth = 24 * density
        private var segments: List<Segment> = emptyList()
        private val bounds = mutableListOf<RectF>()

        /** The state chosen by the filter, or null for “All”. */
        var chosen: CardState? = null
            set(value) {
                field = value
                invalidate()
            }

        /** Called with the state that was tapped, or null when the chosen one was tapped again. */
        var onStatePicked: ((CardState?) -> Unit)? = null

        /** Sets the count per state for the current search, in the order the bar shows them. */
        fun setCounts(counts: Map<CardState, Int>) {
            val colours =
                mapOf(
                    CardState.New to CommonR.attr.newCountColor,
                    CardState.Learning to CommonR.attr.learnCountColor,
                    CardState.Review to CommonR.attr.reviewCountColor,
                    CardState.Suspended to CommonR.attr.suspendedColor,
                )
            segments =
                colours.map { (state, attr) ->
                    Segment(state, counts[state] ?: 0, MaterialColors.getColor(context, attr, 0))
                }
            visibility = if (segments.sumOf { it.count } == 0) GONE else VISIBLE
            requestLayout()
            invalidate()
        }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            setMeasuredDimension(
                MeasureSpec.getSize(widthMeasureSpec),
                (chosenHeight + 2 * density).toInt(),
            )
        }

        private fun layoutBounds() {
            bounds.clear()
            val total = segments.sumOf { it.count }.takeIf { it > 0 } ?: return
            val available = width - paddingLeft - paddingRight - gap * (segments.size - 1)
            var x = paddingLeft.toFloat()
            val centre = (height / 2).toFloat()
            segments.forEach { segment ->
                val w = max(minWidth, available * segment.count / total)
                val h = if (chosen == segment.state) chosenHeight else barHeight
                bounds += RectF(x, centre - h / 2, x + w, centre + h / 2)
                x += w + gap
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            layoutBounds()
            segments.forEachIndexed { index, segment ->
                val box = bounds.getOrNull(index) ?: return@forEachIndexed
                val dim = chosen != null && chosen != segment.state
                paint.color = segment.colour
                paint.alpha = if (dim) (255 * 0.38f).toInt() else 255
                rect.set(box)
                canvas.drawRoundRect(rect, box.height() / 2, box.height() / 2, paint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_UP) return true
            layoutBounds()
            val index = bounds.indexOfFirst { it.contains(event.x, event.y) }
            if (index < 0) return true
            val tapped = segments[index].state
            onStatePicked?.invoke(if (chosen == tapped) null else tapped)
            performClick()
            return true
        }
    }
