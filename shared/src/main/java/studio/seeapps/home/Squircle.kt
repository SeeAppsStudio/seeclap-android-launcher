package studio.seeapps.home

import android.graphics.Outline
import android.graphics.Path
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider

object Squircle {

    const val ROUND = 0.20f
    private const val K = 1.52866483f

    private val C = floatArrayOf(
        1.08849323f, 0f, 0.86840689f, 0f, 0.63149399f, 0.07491100f,
        0.37282392f, 0.16905899f, 0.16905899f, 0.37282392f, 0.07491100f, 0.63149399f,
        0f, 0.86840689f, 0f, 1.08849323f, 0f, K)

    fun into(path: Path, l: Float, t: Float, r: Float, b: Float, radius: Float): Path {
        path.reset()
        val rad = minOf(radius, (r - l) / (2 * K), (b - t) / (2 * K))
        if (rad < 0.5f) {
            path.addRect(l, t, r, b, Path.Direction.CW)
            return path
        }
        val s = K * rad
        path.moveTo(l + s, t)
        path.lineTo(r - s, t)
        corner(path, r, t, -1f, 0f, 0f, 1f, rad)
        path.lineTo(r, b - s)
        corner(path, r, b, 0f, -1f, -1f, 0f, rad)
        path.lineTo(l + s, b)
        corner(path, l, b, 1f, 0f, 0f, -1f, rad)
        path.lineTo(l, t + s)
        corner(path, l, t, 0f, 1f, 1f, 0f, rad)
        path.close()
        return path
    }

    private fun corner(p: Path, cx: Float, cy: Float, ux: Float, uy: Float, vx: Float, vy: Float, rad: Float) {
        for (i in 0 until 18 step 6) p.cubicTo(
            cx + (C[i] * ux + C[i + 1] * vx) * rad, cy + (C[i] * uy + C[i + 1] * vy) * rad,
            cx + (C[i + 2] * ux + C[i + 3] * vx) * rad, cy + (C[i + 2] * uy + C[i + 3] * vy) * rad,
            cx + (C[i + 4] * ux + C[i + 5] * vx) * rad, cy + (C[i + 4] * uy + C[i + 5] * vy) * rad)
    }
}

fun squircleOutline(radius: () -> Float) = object : ViewOutlineProvider() {
    private val path = Path()

    @Suppress("DEPRECATION")
    override fun getOutline(view: View, outline: Outline) {
        Squircle.into(path, 0f, 0f, view.width.toFloat(), view.height.toFloat(), radius())
        if (Build.VERSION.SDK_INT >= 30) outline.setPath(path)
        else if (path.isConvex) outline.setConvexPath(path)
        else outline.setRoundRect(0, 0, view.width, view.height, radius())
    }
}
