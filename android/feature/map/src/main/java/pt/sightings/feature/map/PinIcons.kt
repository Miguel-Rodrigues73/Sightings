package pt.sightings.feature.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import pt.sightings.core.data.model.Category

/**
 * The map's pins, drawn on a Canvas (no image files): a coloured dot per category when zoomed
 * out, and a round photo bubble with a pointer when zoomed in. The selected pin is bigger.
 */
internal class PinIcons(private val context: Context) {

    private val density = context.resources.displayMetrics.density
    private val dots = mutableMapOf<Pair<Category, Boolean>, Drawable>()

    fun dot(category: Category, selected: Boolean): Drawable = dots.getOrPut(category to selected) {
        val size = px(if (selected) 26f else 18f)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = size / 2f
        canvas.drawCircle(r, r, r, fill(WHITE))
        canvas.drawCircle(r, r, r - px(2.5f), fill(categoryColor(category)))
        BitmapDrawable(context.resources, bitmap)
    }

    /** The photo in a circle with a ring in the category's colour, and a pointer underneath. */
    fun photo(photo: Bitmap, category: Category, selected: Boolean): Drawable {
        val diameter = px(if (selected) 60f else 44f)
        val ring = px(3f).toFloat()
        val pointer = px(8f).toFloat()
        val bitmap = Bitmap.createBitmap(diameter, diameter + pointer.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = diameter / 2f
        val color = categoryColor(category)

        val tip = Path().apply {
            moveTo(r - pointer, diameter - ring * 2)
            lineTo(r + pointer, diameter - ring * 2)
            lineTo(r, diameter + pointer)
            close()
        }
        canvas.drawPath(tip, fill(color))
        canvas.drawCircle(r, r, r, fill(color))
        canvas.drawCircle(r, r, r - ring, fill(WHITE))

        // Centre-crop the photo into the inner circle.
        val inner = r - ring * 1.6f
        val scale = (inner * 2) / minOf(photo.width, photo.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(r - photo.width * scale / 2f, r - photo.height * scale / 2f)
        }
        val shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
        canvas.drawCircle(r, r, inner, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader })
        return BitmapDrawable(context.resources, bitmap)
    }

    /** You: a blue dot with a white ring and a soft halo. */
    val me: Drawable by lazy {
        val size = px(30f)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = size / 2f
        canvas.drawCircle(r, r, r, fill(0x331A73E8))
        canvas.drawCircle(r, r, px(8f).toFloat(), fill(WHITE))
        canvas.drawCircle(r, r, px(6f).toFloat(), fill(0xFF1A73E8.toInt()))
        BitmapDrawable(context.resources, bitmap)
    }

    private fun px(dp: Float): Int = (dp * density).toInt().coerceAtLeast(1)

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}

/** One colour per category, used for the pins and, as a legend, on the filter chips. */
internal fun categoryColor(category: Category): Int = when (category) {
    Category.BIRD -> 0xFF1E88E5
    Category.PLANT -> 0xFF43A047
    Category.INSECT -> 0xFFF9A825
    Category.FUNGI -> 0xFF8D6E63
    Category.MAMMAL -> 0xFFF4511E
    Category.HERP -> 0xFF00897B
    Category.OTHER -> 0xFF8E24AA
}.toInt()
